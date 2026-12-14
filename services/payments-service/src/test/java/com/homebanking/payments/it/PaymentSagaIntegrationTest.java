package com.homebanking.payments.it;

import com.homebanking.testing.kafka.DeadLetterAssertions;
import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@ExtendWith(OutputCaptureExtension.class)
class PaymentSagaIntegrationTest extends PaymentsIntegrationTestSupport {

    // AC-012-03
    @Test
    void accountDebited_completesThePaymentWithCompletedAt() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Pay pay = newPayment(commands);
        clock.advance(Duration.ofSeconds(3));
        Instant now = clock.instant();

        replyAndAwait(pay, "AccountDebited", null);

        assertThat(status(pay.id())).isEqualTo("COMPLETED");
        Map<String, Object> view = detail(pay);
        assertThat(view.get("status")).isEqualTo("COMPLETED");
        assertThat(Instant.parse((String) view.get("completedAt"))).isEqualTo(now);
        assertThat(view.get("failureReason")).isNull();
        assertThat(nextTimeoutAt(pay.id())).isNull();
        // the saga publishes nothing else
        assertThat(settledRecords(commands, pay)).hasSize(1);
        assertThat(jdbc.queryForList("select distinct message_type from outbox_message where payload like ?",
                String.class, "%" + pay.id() + "%")).containsExactly("DebitAccount.v1");
    }

    // AC-012-04
    @ParameterizedTest
    @ValueSource(strings = {"INSUFFICIENT_FUNDS", "ACCOUNT_NOT_FOUND", "NOT_ACCOUNT_OWNER", "CURRENCY_MISMATCH"})
    void accountDebitRejected_failsWithReason_neverDeadLettered(String reason) throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Pay pay = newPayment(commands);

        replyAndAwait(pay, "AccountDebitRejected", reason);

        assertThat(status(pay.id())).isEqualTo("FAILED");
        Map<String, Object> view = detail(pay);
        assertThat(view.get("failureReason")).isEqualTo(reason);
        assertThat(view.get("completedAt")).isNull();
        clock.advance(Duration.ofHours(1));
        timeouts.resendDueCommands();
        assertThat(settledRecords(commands, pay)).hasSize(1);
        assertNothingInDlt(dlt, pay);
    }

    // AC-012-05
    @Test
    void timeouts_resendTheSameCommandWithBackoff_thenGiveUpWithRequiresAttentionAndErrorLog(CapturedOutput output)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Pay pay = newPayment(commands);
        Instant created = clock.instant();

        // nothing before the deadline
        clock.advance(Duration.ofSeconds(9));
        assertThat(timeouts.resendDueCommands()).isZero();
        assertThat(stepAttempts(pay.id())).isEqualTo(1);

        // attempt 2 at 10 s, next deadline +20 s; attempt 3 at 30 s, next +30 s (cap); attempt 4 at 60 s
        clock.set(created.plusSeconds(10));
        assertThat(timeouts.resendDueCommands()).isEqualTo(1);
        assertThat(stepAttempts(pay.id())).isEqualTo(2);
        clock.set(created.plusSeconds(29));
        assertThat(timeouts.resendDueCommands()).isZero();
        clock.set(created.plusSeconds(30));
        assertThat(timeouts.resendDueCommands()).isEqualTo(1);
        clock.set(created.plusSeconds(60));
        assertThat(timeouts.resendDueCommands()).isEqualTo(1);
        assertThat(stepAttempts(pay.id())).isEqualTo(4);
        assertThat(status(pay.id())).isEqualTo("PENDING");

        List<ConsumerRecord<String, String>> sent = awaitCommands(commands, pay, 4);
        assertThat(sent).hasSize(4);
        assertThat(sent.stream().map(PaymentsIntegrationTestSupport::messageId).distinct()).hasSize(4);
        assertThat(sent.stream().map(ConsumerRecord::value).distinct()).as("same payload").hasSize(1);
        assertThat(sent).allSatisfy(r -> assertThat(KafkaTestConsumer.headers(r))
                .containsEntry("correlationId", pay.corr()).containsEntry("replyTo", REPLIES));
        assertThat(debitCommands(pay.id())).isEqualTo(4);

        // attempts exhausted: gives up, sends nothing
        clock.set(created.plusSeconds(90));
        assertThat(timeouts.resendDueCommands()).isEqualTo(1);
        assertThat(status(pay.id())).isEqualTo("REQUIRES_ATTENTION");
        assertThat(attentionReason(pay.id())).isEqualTo("DEBIT_TIMEOUT");
        assertThat(nextTimeoutAt(pay.id())).isNull();
        assertThat(settledRecords(commands, pay)).hasSize(4);
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(output.getAll().lines()
                .filter(l -> l.contains("ERROR") && l.contains(pay.id().toString()))
                .anyMatch(l -> l.contains("DEBIT_TIMEOUT") && l.contains(pay.corr()))).isTrue());
        assertThat(detail(pay)).doesNotContainKeys("attentionReason", "stepAttempts", "nextTimeoutAt")
                .containsEntry("status", "REQUIRES_ATTENTION");

        // a reply after giving up changes nothing and is logged at ERROR
        replyAndAwait(pay, "AccountDebited", null);
        assertThat(status(pay.id())).isEqualTo("REQUIRES_ATTENTION");
        assertThat(detail(pay).get("completedAt")).isNull();
        assertThat(output.getAll().lines().filter(l -> l.contains("ERROR") && l.contains("arrived after"))
                .anyMatch(l -> l.contains(pay.id().toString()))).isTrue();
    }

    // AC-012-05: the timeout never touches a payment that already finished
    @Test
    void timeouts_ignoreFinalPayments() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Pay pay = newPayment(commands);
        replyAndAwait(pay, "AccountDebited", null);

        clock.advance(Duration.ofHours(1));

        assertThat(timeouts.resendDueCommands()).isZero();
        assertThat(status(pay.id())).isEqualTo("COMPLETED");
        assertThat(settledRecords(commands, pay)).hasSize(1);
    }

    // AC-012-06
    @Test
    void duplicateReplies_sameMessageIdOrSameContentNewMessageId_applyOnce() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Pay pay = newPayment(commands);
        String id = UUID.randomUUID().toString();

        replyWithMessageId(pay, id, "AccountDebited", null);
        replyWithMessageId(pay, id, "AccountDebited", null);
        String again = reply(pay, "AccountDebited", null);
        awaitStatus(pay.id(), "COMPLETED");
        awaitProcessed(again);
        Object completedAt = detail(pay).get("completedAt");

        clock.advance(Duration.ofMinutes(5));
        replyAndAwait(pay, "AccountDebited", null);

        assertThat(detail(pay).get("completedAt")).isEqualTo(completedAt);
        assertThat(settledRecords(commands, pay)).hasSize(1);
        assertNothingInDlt(dlt, pay);
    }

    // AC-012-06: the reply caused by a re-sent command arrives twice
    @Test
    void duplicateReplyCausedByAResend_changesNothingTwice() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Pay pay = newPayment(commands);
        clock.advance(Duration.ofSeconds(10));
        assertThat(timeouts.resendDueCommands()).isEqualTo(1);

        replyAndAwait(pay, "AccountDebited", null);
        replyAndAwait(pay, "AccountDebited", null);

        assertThat(status(pay.id())).isEqualTo("COMPLETED");
        assertThat(settledRecords(commands, pay)).hasSize(2);
        assertNothingInDlt(dlt, pay);
    }

    // AC-012-06: late replies on a final state, or with an operationId of no step
    @Test
    void lateAndMisplacedReplies_areIgnored_neverDeadLettered() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Pay completed = newPayment(commands);
        replyAndAwait(completed, "AccountDebited", null);
        Pay failed = newPayment(commands);
        replyAndAwait(failed, "AccountDebitRejected", "INSUFFICIENT_FUNDS");
        Pay pending = newPayment(commands);

        replyAndAwait(completed, "AccountDebitRejected", "INSUFFICIENT_FUNDS");
        replyAndAwait(failed, "AccountDebited", null);
        String strayId = UUID.randomUUID().toString();
        KafkaTestProducer.send(broker, REPLIES, pending.id().toString(),
                replyJson("AccountDebited", UUID.randomUUID(), pending.id(), pending.account(), null),
                KafkaTestProducer.envelope(strayId, "AccountDebited.v1", pending.corr()));
        awaitProcessed(strayId);

        assertThat(status(completed.id())).isEqualTo("COMPLETED");
        assertThat(status(failed.id())).isEqualTo("FAILED");
        assertThat(detail(failed).get("failureReason")).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(status(pending.id())).isEqualTo("PENDING");
        for (Pay p : List.of(completed, failed, pending)) {
            assertNothingInDlt(dlt, p);
        }
    }

    // AC-012-06
    @ParameterizedTest
    @ValueSource(strings = {"AccountDebited", "AccountDebitRejected"})
    void replyWithUnknownSagaId_goesStraightToTheDlt_andConsumerKeepsWorking(String type) throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Pay real = newPayment(commands);
        UUID unknown = UUID.randomUUID();
        String key = unknown.toString();
        int payments = count("payment");

        KafkaTestProducer.send(broker, REPLIES, key,
                replyJson(type, op(unknown), unknown, newAccountNumber(), "INSUFFICIENT_FUNDS"),
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), type + ".v1", "corr-ghost"));

        ConsumerRecord<String, String> dead = dlt.awaitRecord(key, TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, REPLIES, key, dead);
        assertThat(count("payment")).isEqualTo(payments);
        replyAndAwait(real, "AccountDebited", null);
        assertThat(status(real.id())).isEqualTo("COMPLETED");
    }

    // AC-012-06: credit replies are never expected on this topic
    @ParameterizedTest
    @ValueSource(strings = {"AccountCredited", "AccountCreditRejected"})
    void creditReply_isAnInvalidMessage_goesToTheDlt_andChangesNothing(String type) throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Pay pay = newPayment(commands);
        String key = pay.id().toString();

        KafkaTestProducer.send(broker, REPLIES, key,
                replyJson(type, op(pay.id()), pay.id(), pay.account(), "ACCOUNT_NOT_FOUND"),
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), type + ".v1", pay.corr()));

        ConsumerRecord<String, String> dead = dlt.awaitRecord(key, TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, REPLIES, key, dead);
        assertThat(status(pay.id())).isEqualTo("PENDING");
    }

    // AC-012-06: poison
    @Test
    void invalidMessagesOnTheRepliesTopic_goToTheDlt() {
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        String key = UUID.randomUUID().toString();

        KafkaTestProducer.send(broker, REPLIES, key, "this is not json",
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), "AccountDebited.v1", "corr-poison"));

        assertThat(dlt.awaitRecord(key, TIMEOUT)).isNotNull();
    }

    // AC-012-07
    @Test
    void raceBetweenTheTimeoutJobAndAReply_leavesOneConsistentOutcomeAndNoExtraCommand() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        for (int round = 0; round < 3; round++) {
            Pay pay = newPayment(commands);
            clock.advance(Duration.ofSeconds(10));
            CountDownLatch go = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<Integer> job = pool.submit(() -> {
                    go.await();
                    return timeouts.resendDueCommands();
                });
                Future<String> kafkaReply = pool.submit(() -> {
                    go.await();
                    return reply(pay, "AccountDebited", null);
                });
                go.countDown();
                job.get();
                awaitProcessed(kafkaReply.get());
            } finally {
                pool.shutdownNow();
            }

            assertThat(status(pay.id())).isEqualTo("COMPLETED");
            // the original command plus at most the one re-send that won the lock before the reply
            int sent = debitCommands(pay.id());
            assertThat(sent).isBetween(1, 2);
            clock.advance(Duration.ofHours(1));
            timeouts.resendDueCommands();
            assertThat(debitCommands(pay.id())).isEqualTo(sent);
            assertThat(settledRecords(commands, pay)).hasSize(sent);
        }
    }
}
