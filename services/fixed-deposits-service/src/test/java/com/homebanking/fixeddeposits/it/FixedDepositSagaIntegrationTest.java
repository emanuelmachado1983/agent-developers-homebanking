package com.homebanking.fixeddeposits.it;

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

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@ExtendWith(OutputCaptureExtension.class)
class FixedDepositSagaIntegrationTest extends FixedDepositsIntegrationTestSupport {

    // ------------------------------------------------------------------ AC-010-03

    // AC-010-03
    @Test
    void accountDebited_movesToActiveWithConstitutedAtAndMaturesAtAndNoTimeout() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Dep dep = newDeposit(commands, "ARS", "100000.00", 90);
        Instant now = clock.instant();

        replyAndAwait(dep, "AccountDebited", "debit", null);

        assertThat(status(dep.id())).isEqualTo("ACTIVE");
        Map<String, Object> view = detail(dep);
        assertThat(view.get("status")).isEqualTo("ACTIVE");
        assertThat(Instant.parse((String) view.get("constitutedAt"))).isEqualTo(now);
        assertThat(Instant.parse((String) view.get("maturesAt"))).isEqualTo(now.plus(DAY.multipliedBy(90)));
        assertThat(view.get("paidAt")).isNull();
        assertThat(view.get("failureReason")).isNull();
        assertThat(nextTimeoutAt(dep.id())).as("ACTIVE has no timeout").isNull();
        // nothing is paid at constitution
        assertThat(settledRecords(commands, dep, "CreditAccount.v1")).isEmpty();
    }

    // ------------------------------------------------------------------ AC-010-04

    // AC-010-04
    @Test
    void accountDebitRejected_insufficientFunds_failsWithReasonAndNeverSendsAPayout() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Dep dep = newDeposit(commands);

        replyAndAwait(dep, "AccountDebitRejected", "debit", "INSUFFICIENT_FUNDS");

        assertThat(status(dep.id())).isEqualTo("FAILED");
        Map<String, Object> view = detail(dep);
        assertThat(view.get("status")).isEqualTo("FAILED");
        assertThat(view.get("failureReason")).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(view.get("constitutedAt")).isNull();
        assertThat(view.get("maturesAt")).isNull();
        // time passes and the jobs run: still nothing is paid and nothing is re-sent
        clock.advance(DAY.multipliedBy(400));
        maturity.payMaturedDeposits();
        timeouts.resendDueCommands();
        assertThat(status(dep.id())).isEqualTo("FAILED");
        assertThat(settledRecords(commands, dep, "CreditAccount.v1")).isEmpty();
        assertThat(settledRecords(commands, dep, "DebitAccount.v1")).hasSize(1);
        // a business rejection is a normal outcome, never a DLT record
        assertNothingInDlt(dlt, dep);
    }

    // AC-010-04
    @ParameterizedTest
    @ValueSource(strings = {"ACCOUNT_NOT_FOUND", "NOT_ACCOUNT_OWNER", "CURRENCY_MISMATCH"})
    void accountDebitRejected_otherReasons_failWithThatReason(String reason) throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Dep dep = newDeposit(commands);

        replyAndAwait(dep, "AccountDebitRejected", "debit", reason);

        assertThat(status(dep.id())).isEqualTo("FAILED");
        assertThat(detail(dep).get("failureReason")).isEqualTo(reason);
    }

    // ------------------------------------------------------------------ AC-010-05

    // AC-010-05
    @Test
    void maturity_sendsNothingBeforeMaturesAt_andExactlyOnePayoutAtMaturesAt_thenCreditedPays() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Dep dep = newDeposit(commands);
        replyAndAwait(dep, "AccountDebited", "debit", null);
        Instant maturesAt = Instant.parse((String) detail(dep).get("maturesAt"));

        // one millisecond before: nothing
        clock.set(maturesAt.minusMillis(1));
        maturity.payMaturedDeposits();
        assertThat(status(dep.id())).isEqualTo("ACTIVE");
        assertThat(settledRecords(commands, dep, "CreditAccount.v1")).isEmpty();

        // exactly at maturesAt: one payout command
        clock.set(maturesAt);
        maturity.payMaturedDeposits();
        assertThat(status(dep.id())).isEqualTo("MATURING");
        List<ConsumerRecord<String, String>> credits = awaitCommands(commands, dep, "CreditAccount.v1", 1);
        // running the job again (and later) never sends a second payout
        maturity.payMaturedDeposits();
        clock.advance(Duration.ofHours(5));
        maturity.payMaturedDeposits();
        assertThat(settledRecords(commands, dep, "CreditAccount.v1")).hasSize(1);
        assertThat(payoutCommands(dep.id())).isEqualTo(1);

        ConsumerRecord<String, String> credit = credits.getFirst();
        assertThat(credit.key()).isEqualTo(dep.account());
        Map<String, Object> payload = json(credit.value());
        assertThat(payload).containsOnlyKeys("operationId", "sagaId", "accountNumber", "amount", "currency",
                "entryType", "description");
        assertThat(payload.get("operationId")).isEqualTo(op(dep.id(), "payout").toString());
        assertThat(payload.get("sagaId")).isEqualTo(dep.id().toString());
        assertThat(payload.get("accountNumber")).isEqualTo(dep.account());
        assertThat(payload.get("amount")).isEqualTo("102383.56");
        assertThat(payload.get("currency")).isEqualTo("ARS");
        assertThat(payload.get("entryType")).isEqualTo("FIXED_DEPOSIT_PAYOUT");
        assertThat(payload.get("description")).isNull();
        // correlationId of the POST that created the deposit, causationId = the deposit id
        assertEnvelope(credit, "CreditAccount.v1", dep.corr(), dep.id().toString(), REPLIES);

        Instant paidMoment = clock.instant();
        replyAndAwait(dep, "AccountCredited", "payout", null);
        assertThat(status(dep.id())).isEqualTo("PAID");
        Map<String, Object> view = detail(dep);
        assertThat(view.get("status")).isEqualTo("PAID");
        assertThat(Instant.parse((String) view.get("paidAt"))).isEqualTo(paidMoment);
        assertThat(nextTimeoutAt(dep.id())).isNull();
    }

    // AC-010-05: catch-up, a deposit that matured long ago is paid on the next run, all matured ones in one run
    @Test
    void maturity_depositsThatMaturedWhileThePauseLasted_arePaidOnTheNextRun() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Dep first = newDeposit(commands, "ARS", "5000.00", 30);
        Dep second = newDeposit(commands, "USD", "200.00", 60);
        replyAndAwait(first, "AccountDebited", "debit", null);
        replyAndAwait(second, "AccountDebited", "debit", null);

        clock.advance(DAY.multipliedBy(1000));
        maturity.payMaturedDeposits();

        assertThat(status(first.id())).isEqualTo("MATURING");
        assertThat(status(second.id())).isEqualTo("MATURING");
        assertThat(awaitCommands(commands, first, "CreditAccount.v1", 1)).hasSize(1);
        Map<String, Object> usd = json(awaitCommands(commands, second, "CreditAccount.v1", 1).getFirst().value());
        assertThat(usd.get("currency")).isEqualTo("USD");
        assertThat(usd.get("amount")).isEqualTo("200.25"); // 200.00 x 0.75% x 60/365 = 0.2466 -> 0.25
    }

    // ------------------------------------------------------------------ AC-010-07

    // AC-010-07
    @Test
    void payoutRejected_requiresAttentionAndLogsAnErrorWithIdAndCorrelationId(CapturedOutput output)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Dep dep = newDeposit(commands);
        toMaturing(commands, dep);

        replyAndAwait(dep, "AccountCreditRejected", "payout", "ACCOUNT_NOT_FOUND");

        assertThat(status(dep.id())).isEqualTo("REQUIRES_ATTENTION");
        assertThat(attentionReason(dep.id())).isEqualTo("PAYOUT_REJECTED");
        assertThat(nextTimeoutAt(dep.id())).isNull();
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(output.getAll().lines()
                .filter(l -> l.contains("ERROR") && l.contains(dep.id().toString()))
                .anyMatch(l -> l.contains("PAYOUT_REJECTED") && l.contains(dep.corr()))).isTrue());
        // the rejection is not a poison message
        assertNothingInDlt(dlt, dep);
        // nothing is re-sent, no second payout
        clock.advance(Duration.ofHours(1));
        timeouts.resendDueCommands();
        assertThat(settledRecords(commands, dep, "CreditAccount.v1")).hasSize(1);
        // the internals are not in the REST body
        assertThat(detail(dep)).doesNotContainKeys("attentionReason", "stepAttempts", "nextTimeoutAt");
        assertThat(detail(dep).get("status")).isEqualTo("REQUIRES_ATTENTION");
    }

    // ------------------------------------------------------------------ AC-010-09

    // AC-010-09
    @Test
    void duplicateReplies_sameMessageIdOrSameContentNewMessageId_applyOnceAndSendNothingTwice() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Dep dep = newDeposit(commands);
        String debitedId = UUID.randomUUID().toString();

        replyWithMessageId(dep, debitedId, "AccountDebited", "debit", null);
        replyWithMessageId(dep, debitedId, "AccountDebited", "debit", null);
        String again = reply(dep, "AccountDebited", "debit", null);
        awaitStatus(dep.id(), "ACTIVE");
        awaitProcessed(again);
        Object matures = detail(dep).get("maturesAt");

        clock.advance(DAY.multipliedBy(30));
        maturity.payMaturedDeposits();
        awaitCommands(commands, dep, "CreditAccount.v1", 1);
        String creditedId = UUID.randomUUID().toString();
        replyWithMessageId(dep, creditedId, "AccountCredited", "payout", null);
        replyWithMessageId(dep, creditedId, "AccountCredited", "payout", null);
        String creditedAgain = reply(dep, "AccountCredited", "payout", null);
        awaitStatus(dep.id(), "PAID");
        awaitProcessed(creditedAgain);

        assertThat(detail(dep).get("maturesAt")).isEqualTo(matures);
        assertThat(settledRecords(commands, dep, "DebitAccount.v1")).hasSize(1);
        assertThat(settledRecords(commands, dep, "CreditAccount.v1")).hasSize(1);
        assertNothingInDlt(dlt, dep);
    }

    // AC-010-09: late replies on every final or advanced state change nothing, never DLT
    @Test
    void lateAndMisplacedReplies_areIgnored_neverDeadLettered_andChangeNothing() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);

        // PAID: every reply is late
        Dep paid = newDeposit(commands);
        toMaturing(commands, paid);
        replyAndAwait(paid, "AccountCredited", "payout", null);
        Object paidAt = detail(paid).get("paidAt");
        // FAILED
        Dep failed = newDeposit(commands);
        replyAndAwait(failed, "AccountDebitRejected", "debit", "INSUFFICIENT_FUNDS");
        // ACTIVE: a payout reply arrives early, a second debit reply with a different outcome arrives late
        Dep active = newDeposit(commands);
        toActive(active);
        // PENDING: a payout reply (wrong step) arrives
        Dep pending = newDeposit(commands);

        for (String[] r : new String[][]{
                {"AccountDebited", "debit"}, {"AccountDebitRejected", "debit"},
                {"AccountCredited", "payout"}, {"AccountCreditRejected", "payout"}}) {
            replyAndAwait(paid, r[0], r[1], "INSUFFICIENT_FUNDS");
            replyAndAwait(failed, r[0], r[1], "INSUFFICIENT_FUNDS");
        }
        replyAndAwait(active, "AccountCredited", "payout", null);
        replyAndAwait(active, "AccountCreditRejected", "payout", "ACCOUNT_NOT_FOUND");
        replyAndAwait(active, "AccountDebitRejected", "debit", "INSUFFICIENT_FUNDS");
        replyAndAwait(pending, "AccountCredited", "payout", null);
        replyAndAwait(pending, "AccountCreditRejected", "payout", "ACCOUNT_NOT_FOUND");
        // a reply with an operationId that belongs to no step of the deposit
        KafkaTestProducer.send(broker, REPLIES, pending.id().toString(),
                replyJson("AccountDebited", UUID.randomUUID(), pending.id(), pending.account(), null),
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), "AccountDebited.v1", pending.corr()));
        awaitOutboxDrained();

        assertThat(status(paid.id())).isEqualTo("PAID");
        assertThat(detail(paid).get("paidAt")).isEqualTo(paidAt);
        assertThat(status(failed.id())).isEqualTo("FAILED");
        assertThat(detail(failed).get("failureReason")).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(status(active.id())).isEqualTo("ACTIVE");
        assertThat(status(pending.id())).isEqualTo("PENDING");
        assertThat(settledRecords(commands, paid, "CreditAccount.v1")).hasSize(1);
        assertThat(settledRecords(commands, failed, "CreditAccount.v1")).isEmpty();
        assertThat(settledRecords(commands, active, "CreditAccount.v1")).isEmpty();
        assertThat(settledRecords(commands, pending, "CreditAccount.v1")).isEmpty();
        for (Dep d : List.of(paid, failed, active, pending)) {
            assertNothingInDlt(dlt, d);
        }
    }

    // AC-010-09
    @ParameterizedTest
    @ValueSource(strings = {"AccountDebited", "AccountDebitRejected", "AccountCredited", "AccountCreditRejected"})
    void replyWithUnknownSagaId_goesStraightToTheDltWithoutRetries_andConsumerKeepsWorking(String type)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Dep real = newDeposit(commands);
        UUID unknown = UUID.randomUUID();
        String key = unknown.toString();
        int deposits = count("fixed_deposit");

        KafkaTestProducer.send(broker, REPLIES, key,
                replyJson(type, op(unknown, "debit"), unknown, newAccountNumber(), "INSUFFICIENT_FUNDS"),
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), type + ".v1", "corr-ghost"));

        ConsumerRecord<String, String> dead = dlt.awaitRecord(key, TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, REPLIES, key, dead);
        assertThat(count("fixed_deposit")).isEqualTo(deposits);
        // the consumer is not poisoned
        replyAndAwait(real, "AccountDebited", "debit", null);
        assertThat(status(real.id())).isEqualTo("ACTIVE");
    }

    // AC-010-09: poison messages on the replies topic go to the DLT
    @Test
    void invalidMessagesOnTheRepliesTopic_goToTheDlt() throws Exception {
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        String key = UUID.randomUUID().toString();

        KafkaTestProducer.send(broker, REPLIES, key, "this is not json",
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), "AccountDebited.v1", "corr-poison"));

        ConsumerRecord<String, String> dead = dlt.awaitRecord(key, TIMEOUT);
        assertThat(dead).isNotNull();
    }

    // D-010-06: this service publishes only commands (nothing on any events topic)
    @Test
    void completeLifecycle_publishesOnlyCommands() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Dep dep = newDeposit(commands);
        toMaturing(commands, dep);
        replyAndAwait(dep, "AccountCredited", "payout", null);
        awaitOutboxDrained();

        assertThat(jdbc.queryForList("select distinct message_type from outbox_message where payload like ?",
                String.class, "%" + dep.id() + "%")).containsExactlyInAnyOrder("DebitAccount.v1", "CreditAccount.v1");
    }
}
