package com.homebanking.cards.it;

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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** The card payment saga: every transition, timeouts, duplicates, late replies, DLT (AC-016-07, AC-016-09). */
@ExtendWith(OutputCaptureExtension.class)
class CardsPaymentSagaIntegrationTest extends CardsIntegrationTestSupport {

    /** A card with a closed statement of 5000.00 and a PENDING payment of {@code amount}. */
    Pay pendingPayment(String amount) throws Exception {
        CardRef card = newCard();
        buy(card, "5000.00", 1);
        closeAt(card.closingAt(1));
        clockAt(card.closingAt(1).plus(HOUR));
        return startPayment(card, amount);
    }

    // AC-016-07
    @Test
    void accountDebited_completesThePayment_andLowersDebtOutstandingAndRaisesAvailableCredit() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Pay pay = pendingPayment("1150.00");
        clock.advance(Duration.ofSeconds(3));
        Instant now = clock.instant();
        Map<String, Object> before = card(pay.card());

        replyAndAwait(pay, "AccountDebited", null);

        assertThat(paymentStatus(pay.id())).isEqualTo("COMPLETED");
        Map<String, Object> view = paymentView(pay);
        assertThat(view.get("status")).isEqualTo("COMPLETED");
        assertThat(Instant.parse((String) view.get("completedAt"))).isEqualTo(now);
        assertThat(view.get("failureReason")).isNull();
        assertThat(nextTimeoutAt(pay.id())).isNull();
        Map<String, Object> after = card(pay.card());
        assertThat(before.get("debt")).isEqualTo("5000.00");
        assertThat(after.get("debt")).isEqualTo("3850.00");
        assertThat(after.get("availableCredit")).isEqualTo("496150.00");
        assertThat(lastStatement(after).get("outstanding")).isEqualTo("3850.00");
        assertThat(lastStatement(after).get("paidSinceClosing")).isEqualTo("1150.00");
        assertThat(lastStatement(after).get("minimumCovered")).isEqualTo(true);
        assertDebtInvariant(pay.card());
        // the saga publishes nothing else
        assertThat(settledRecords(commands, pay)).hasSize(1);
        assertThat(jdbc.queryForList("select distinct message_type from outbox_message where payload like ?",
                String.class, "%" + pay.id() + "%")).containsExactly("DebitAccount.v1");
    }

    // AC-016-07
    @ParameterizedTest
    @ValueSource(strings = {"INSUFFICIENT_FUNDS", "ACCOUNT_NOT_FOUND", "NOT_ACCOUNT_OWNER", "CURRENCY_MISMATCH"})
    void accountDebitRejected_failsWithReason_nothingChangesOnTheCard_neverDeadLettered(String reason)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Pay pay = pendingPayment("1150.00");
        Map<String, Object> before = card(pay.card());

        replyAndAwait(pay, "AccountDebitRejected", reason);

        assertThat(paymentStatus(pay.id())).isEqualTo("FAILED");
        Map<String, Object> view = paymentView(pay);
        assertThat(view.get("failureReason")).isEqualTo(reason);
        assertThat(view.get("completedAt")).isNull();
        assertThat(card(pay.card())).isEqualTo(before);
        clock.advance(Duration.ofHours(1));
        timeouts.resendDueCommands();
        assertThat(settledRecords(commands, pay)).hasSize(1);
        assertNothingInDlt(dlt, pay);
    }

    // AC-016-09: SPEC-008 timeouts: same command, new messageId, backoff, then REQUIRES_ATTENTION + ERROR log
    @Test
    void timeouts_resendTheSameCommandWithBackoff_thenGiveUpWithRequiresAttentionAndErrorLog(CapturedOutput output)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Pay pay = pendingPayment("1150.00");
        Instant created = clock.instant();
        Map<String, Object> before = card(pay.card());

        clock.advance(Duration.ofSeconds(9));
        timeouts.resendDueCommands();
        assertThat(stepAttempts(pay.id())).isEqualTo(1);

        clock.set(created.plusSeconds(10));
        timeouts.resendDueCommands();
        assertThat(stepAttempts(pay.id())).isEqualTo(2);
        clock.set(created.plusSeconds(29));
        timeouts.resendDueCommands();
        assertThat(stepAttempts(pay.id())).as("not yet due at 29 s").isEqualTo(2);
        clock.set(created.plusSeconds(30));
        timeouts.resendDueCommands();
        assertThat(stepAttempts(pay.id())).isEqualTo(3);
        clock.set(created.plusSeconds(60));
        timeouts.resendDueCommands();
        assertThat(stepAttempts(pay.id())).isEqualTo(4);
        assertThat(paymentStatus(pay.id())).isEqualTo("PENDING");

        List<ConsumerRecord<String, String>> sent = awaitCommands(commands, pay, 4);
        assertThat(sent).hasSize(4);
        assertThat(sent.stream().map(CardsIntegrationTestSupport::messageId).distinct()).hasSize(4);
        assertThat(sent.stream().map(ConsumerRecord::value).distinct()).as("same payload").hasSize(1);
        assertThat(sent).allSatisfy(r -> assertThat(KafkaTestConsumer.headers(r))
                .containsEntry("correlationId", pay.corr()).containsEntry("replyTo", REPLIES)
                .containsEntry("causationId", pay.id().toString()));
        assertThat(debitCommands(pay.id())).isEqualTo(4);

        clock.set(created.plusSeconds(90));
        timeouts.resendDueCommands();
        assertThat(paymentStatus(pay.id())).isEqualTo("REQUIRES_ATTENTION");
        assertThat(attentionReason(pay.id())).isEqualTo("DEBIT_TIMEOUT");
        assertThat(nextTimeoutAt(pay.id())).isNull();
        assertThat(settledRecords(commands, pay)).hasSize(4);
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(output.getAll().lines()
                .filter(l -> l.contains("ERROR") && l.contains(pay.id().toString()))
                .anyMatch(l -> l.contains("DEBIT_TIMEOUT") && l.contains(pay.corr()))).isTrue());
        assertThat(paymentView(pay)).doesNotContainKeys("attentionReason", "stepAttempts", "nextTimeoutAt")
                .containsEntry("status", "REQUIRES_ATTENTION");
        assertThat(card(pay.card())).as("the card is untouched").isEqualTo(before);

        // a reply after giving up changes nothing and is logged at ERROR
        replyAndAwait(pay, "AccountDebited", null);
        assertThat(paymentStatus(pay.id())).isEqualTo("REQUIRES_ATTENTION");
        assertThat(paymentView(pay).get("completedAt")).isNull();
        assertThat(card(pay.card())).as("no debt change from a reply after giving up").isEqualTo(before);
        assertThat(output.getAll().lines().filter(l -> l.contains("ERROR") && l.contains("arrived after"))
                .anyMatch(l -> l.contains(pay.id().toString()))).isTrue();
    }

    // AC-016-09: a rejection after giving up also changes nothing and logs at ERROR
    @Test
    void rejectionAfterGivingUp_changesNothing_andLogsAtError(CapturedOutput output) throws Exception {
        Pay pay = pendingPayment("100.00");
        for (int i = 0; i < 5; i++) {
            clock.advance(Duration.ofSeconds(100));
            timeouts.resendDueCommands();
        }
        assertThat(paymentStatus(pay.id())).isEqualTo("REQUIRES_ATTENTION");

        replyAndAwait(pay, "AccountDebitRejected", "INSUFFICIENT_FUNDS");

        assertThat(paymentStatus(pay.id())).isEqualTo("REQUIRES_ATTENTION");
        assertThat(paymentView(pay).get("failureReason")).isNull();
        assertThat(output.getAll().lines().filter(l -> l.contains("ERROR") && l.contains("arrived after"))
                .anyMatch(l -> l.contains(pay.id().toString()))).isTrue();
    }

    // AC-016-09: the timeout never touches a payment that already finished
    @Test
    void timeouts_ignoreFinalPayments() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Pay pay = pendingPayment("100.00");
        replyAndAwait(pay, "AccountDebited", null);

        clock.advance(Duration.ofHours(1));

        timeouts.resendDueCommands();
        assertThat(paymentStatus(pay.id())).isEqualTo("COMPLETED");
        assertThat(settledRecords(commands, pay)).hasSize(1);
    }

    // AC-016-09: duplicates (same messageId, or the same content with another messageId) apply the debt once
    @Test
    void duplicateReplies_sameMessageIdOrSameContentNewMessageId_applyOnce() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Pay pay = pendingPayment("1000.00");
        String id = UUID.randomUUID().toString();

        replyWithMessageId(pay, id, "AccountDebited", null);
        replyWithMessageId(pay, id, "AccountDebited", null);
        String again = reply(pay, "AccountDebited", null);
        awaitPaymentStatus(pay.id(), "COMPLETED");
        awaitProcessed(again);
        Object completedAt = paymentView(pay).get("completedAt");
        clock.advance(Duration.ofMinutes(5));
        replyAndAwait(pay, "AccountDebited", null);

        assertThat(paymentView(pay).get("completedAt")).isEqualTo(completedAt);
        assertThat(card(pay.card()).get("debt")).isEqualTo("4000.00");
        assertThat(debtInDb(pay.card())).isEqualByComparingTo("4000.00");
        assertThat(settledRecords(commands, pay)).hasSize(1);
        assertNothingInDlt(dlt, pay);
        assertDebtInvariant(pay.card());
    }

    // AC-016-09: the reply caused by a re-sent command arrives twice
    @Test
    void duplicateReplyCausedByAResend_changesNothingTwice() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Pay pay = pendingPayment("1000.00");
        clock.advance(Duration.ofSeconds(10));
        timeouts.resendDueCommands();
        assertThat(stepAttempts(pay.id())).isEqualTo(2);

        replyAndAwait(pay, "AccountDebited", null);
        replyAndAwait(pay, "AccountDebited", null);

        assertThat(paymentStatus(pay.id())).isEqualTo("COMPLETED");
        assertThat(card(pay.card()).get("debt")).isEqualTo("4000.00");
        assertThat(settledRecords(commands, pay)).hasSize(2);
        assertNothingInDlt(dlt, pay);
    }

    // AC-016-09: late replies on a final state, or with an operationId of no step: ignored, never DLT, no debt change
    @Test
    void lateAndMisplacedReplies_areIgnored_neverDeadLettered() throws Exception {
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);

        Pay completed = pendingPayment("1000.00");
        replyAndAwait(completed, "AccountDebited", null);
        Object completedDebt = card(completed.card()).get("debt");
        replyAndAwait(completed, "AccountDebitRejected", "INSUFFICIENT_FUNDS");
        assertThat(paymentStatus(completed.id())).isEqualTo("COMPLETED");
        assertThat(paymentView(completed).get("failureReason")).isNull();
        assertThat(card(completed.card()).get("debt")).isEqualTo(completedDebt);

        Pay failed = pendingPayment("1000.00");
        replyAndAwait(failed, "AccountDebitRejected", "INSUFFICIENT_FUNDS");
        Object failedDebt = card(failed.card()).get("debt");
        replyAndAwait(failed, "AccountDebited", null);
        assertThat(paymentStatus(failed.id())).isEqualTo("FAILED");
        assertThat(paymentView(failed).get("failureReason")).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(card(failed.card()).get("debt")).isEqualTo(failedDebt);

        Pay pending = pendingPayment("1000.00");
        Object pendingDebt = card(pending.card()).get("debt");
        String strayId = UUID.randomUUID().toString();
        KafkaTestProducer.send(broker, REPLIES, pending.id().toString(),
                replyJson("AccountDebited", UUID.randomUUID(), pending.id(), pending.account(), null),
                KafkaTestProducer.envelope(strayId, "AccountDebited.v1", pending.corr()));
        awaitProcessed(strayId);
        assertThat(paymentStatus(pending.id())).isEqualTo("PENDING");
        assertThat(card(pending.card()).get("debt")).isEqualTo(pendingDebt);

        for (Pay p : List.of(completed, failed, pending)) {
            assertNothingInDlt(dlt, p);
        }
    }

    // AC-016-09: unknown sagaId -> straight to the DLT, the consumer keeps working
    @ParameterizedTest
    @ValueSource(strings = {"AccountDebited", "AccountDebitRejected"})
    void replyWithUnknownSagaId_goesStraightToTheDlt_andConsumerKeepsWorking(String type) throws Exception {
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Pay real = pendingPayment("1000.00");
        UUID unknown = UUID.randomUUID();
        String key = unknown.toString();
        int payments = count("card_payment");

        KafkaTestProducer.send(broker, REPLIES, key,
                replyJson(type, op(unknown), unknown, newAccountNumber(), "INSUFFICIENT_FUNDS"),
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), type + ".v1", "corr-ghost"));

        ConsumerRecord<String, String> dead = dlt.awaitRecord(key, TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, REPLIES, key, dead);
        assertThat(count("card_payment")).isEqualTo(payments);
        replyAndAwait(real, "AccountDebited", null);
        assertThat(paymentStatus(real.id())).isEqualTo("COMPLETED");
    }

    // AC-016-09: credit replies are never expected on this topic
    @ParameterizedTest
    @ValueSource(strings = {"AccountCredited", "AccountCreditRejected"})
    void creditReply_isAnInvalidMessage_goesToTheDlt_andChangesNothing(String type) throws Exception {
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Pay pay = pendingPayment("1000.00");
        String key = pay.id().toString();

        KafkaTestProducer.send(broker, REPLIES, key,
                replyJson(type, op(pay.id()), pay.id(), pay.account(), "ACCOUNT_NOT_FOUND"),
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), type + ".v1", pay.corr()));

        ConsumerRecord<String, String> dead = dlt.awaitRecord(key, TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, REPLIES, key, dead);
        assertThat(paymentStatus(pay.id())).isEqualTo("PENDING");
        assertThat(card(pay.card()).get("debt")).isEqualTo("5000.00");
    }

    // AC-016-09: poison
    @Test
    void invalidMessagesOnTheRepliesTopic_goToTheDlt() {
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        String key = UUID.randomUUID().toString();

        KafkaTestProducer.send(broker, REPLIES, key, "this is not json",
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), "AccountDebited.v1", "corr-poison"));

        assertThat(dlt.awaitRecord(key, TIMEOUT)).isNotNull();
    }

    // AC-016-09: the race between the timeout job and a reply leaves one consistent outcome
    @Test
    void raceBetweenTheTimeoutJobAndAReply_leavesOneConsistentOutcome_andTheDebtIsLoweredOnce() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        for (int round = 0; round < 3; round++) {
            Pay pay = pendingPayment("1000.00");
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

            assertThat(paymentStatus(pay.id())).isEqualTo("COMPLETED");
            assertThat(card(pay.card()).get("debt")).isEqualTo("4000.00");
            int sent = debitCommands(pay.id());
            assertThat(sent).isBetween(1, 2);
            clock.advance(Duration.ofHours(1));
            timeouts.resendDueCommands();
            assertThat(debitCommands(pay.id())).isEqualTo(sent);
            assertThat(settledRecords(commands, pay)).hasSize(sent);
        }
    }

    // AC-016-07: a payment outcome racing with purchases and the closing job loses no update
    @Test
    void paymentOutcomeRacingWithPurchases_loses_noUpdate() throws Exception {
        Pay pay = pendingPayment("1000.00");
        CardRef card = pay.card();
        int purchases = 6;
        ExecutorService pool = Executors.newFixedThreadPool(purchases + 1);
        CountDownLatch ready = new CountDownLatch(purchases + 1);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                return reply(pay, "AccountDebited", null);
            }));
            for (int i = 0; i < purchases; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return status(purchase(card, "urban-market", "10.00", 1));
                }));
            }
            ready.await();
            go.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }
        awaitPaymentStatus(pay.id(), "COMPLETED");

        // 5000.00 + 6 x 10.00 - 1000.00
        assertThat(card(card).get("debt")).isEqualTo("4060.00");
        assertThat(debtInDb(card)).isEqualByComparingTo("4060.00");
        assertDebtInvariant(card);
    }
}
