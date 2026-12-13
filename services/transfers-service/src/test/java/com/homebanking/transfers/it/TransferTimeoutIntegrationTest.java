package com.homebanking.transfers.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.transfers.domain.AttentionReason;
import com.homebanking.transfers.domain.Transfer;
import com.homebanking.transfers.domain.TransferStatus;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * SPEC-008 (saga timeouts), acceptance criteria AC-008-01..06, 08..12 through the real wiring: REST, Kafka (embedded),
 * outbox, pessimistic locks. accounts-service is simulated: "it does not answer" = the test sends no reply.
 * The clock is frozen and moved by the test; one scan of the job = {@code advanceAndScan}.
 */
@ExtendWith(OutputCaptureExtension.class)
class TransferTimeoutIntegrationTest extends SagaTimeoutIntegrationTestSupport {

    // -------------------------------------------------------------------------------------------- helpers

    /** Three re-sends, each at its deadline; returns after the last one (stepAttempts = 4). */
    private void resendUntilLastAttempt(UUID id) {
        for (int i = 0; i < 3; i++) {
            advanceAndScan(CAP);
        }
        assertThat(transfer(id).stepAttempts()).isEqualTo(4);
        assertThat(transfer(id).status().isFinal()).isFalse();
    }

    /** All attempts used and one more timeout: the saga gives up. */
    private void giveUp(UUID id) {
        resendUntilLastAttempt(id);
        advanceAndScan(CAP);
    }

    private static boolean errorLineWith(CapturedOutput output, String... parts) {
        return output.getAll().lines().filter(l -> l.contains("ERROR")).anyMatch(l -> {
            for (String part : parts) {
                if (!l.contains(part)) {
                    return false;
                }
            }
            return true;
        });
    }

    private int outboxRowsOfSaga(UUID sagaId) {
        return jdbc.queryForObject("select count(*) from outbox_message where payload like ?", Integer.class,
                "%" + sagaId + "%");
    }

    // -------------------------------------------------------------------------------------------- AC-008-01

    // AC-008-01
    @Test
    void pendingWithoutReply_afterFirstTimeout_resendsSameDebitCommandWithNewMessageId() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        ConsumerRecord<String, String> original = awaitCommands(commands, saga, "DebitAccount.v1", 1).getFirst();
        assertThat(transfer(saga.id()).stepAttempts()).isEqualTo(1);

        advanceAndScan(FIRST);

        List<ConsumerRecord<String, String>> sent = awaitCommands(commands, saga, "DebitAccount.v1", 2);
        assertThat(settledRecords(commands, saga, "DebitAccount.v1")).hasSize(2);
        ConsumerRecord<String, String> resent = sent.stream()
                .filter(r -> !messageId(r).equals(messageId(original))).findFirst().orElseThrow();
        assertThat(resent.key()).isEqualTo(original.key()).isEqualTo(saga.source());
        assertThat(payload(resent)).isEqualTo(payload(original));
        assertThat(payload(resent).get("operationId")).isEqualTo(op(saga.id(), "debit").toString());
        assertEnvelope(resent, "DebitAccount.v1", saga.corr(), saga.id().toString(), "transfers.replies");
        assertThat(messageId(resent)).isNotEqualTo(messageId(original));
        assertThat(transfer(saga.id()).stepAttempts()).isEqualTo(2);
        assertThat(transfer(saga.id()).status()).isEqualTo(TransferStatus.PENDING);
    }

    // AC-008-01: a second scan at the same instant does not send it again (exactly one new command)
    @Test
    void pending_threeScansAtTheSameInstant_resendOnlyOnce() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);

        advanceAndScan(FIRST);
        timeoutUseCase.resendDueCommands();
        timeoutUseCase.resendDueCommands();

        assertThat(debitCommands(saga.id())).isEqualTo(2);
        assertThat(settledRecords(commands, saga, "DebitAccount.v1")).hasSize(2);
        assertThat(transfer(saga.id()).stepAttempts()).isEqualTo(2);
    }

    // -------------------------------------------------------------------------------------------- AC-008-02

    // AC-008-02 (DEBITED: CreditAccount to the destination)
    @Test
    void debitedWithoutReply_afterTimeout_resendsSameCreditCommandToDestination() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        toDebited(commands, saga);
        UUID creditOp = op(saga.id(), "credit");
        ConsumerRecord<String, String> original = awaitCommands(commands, saga, "CreditAccount.v1", 1).getFirst();
        assertThat(transfer(saga.id()).stepAttempts()).isEqualTo(1);

        advanceAndScan(FIRST);

        awaitCommands(commands, saga, "CreditAccount.v1", 2);
        List<ConsumerRecord<String, String>> credits = settledRecords(commands, saga, "CreditAccount.v1");
        assertThat(credits).hasSize(2);
        ConsumerRecord<String, String> resent = credits.stream()
                .filter(r -> !messageId(r).equals(messageId(original))).findFirst().orElseThrow();
        assertThat(resent.key()).isEqualTo(original.key()).isEqualTo(saga.destination());
        assertThat(payload(resent)).isEqualTo(payload(original));
        assertThat(payload(resent).get("operationId")).isEqualTo(creditOp.toString());
        assertThat(payload(resent).get("accountNumber")).isEqualTo(saga.destination());
        assertThat(payload(resent).get("entryType")).isEqualTo("TRANSFER_IN");
        assertEnvelope(resent, "CreditAccount.v1", saga.corr(), saga.id().toString(), "transfers.replies");
        assertThat(transfer(saga.id()).stepAttempts()).isEqualTo(2);
        assertThat(transfer(saga.id()).status()).isEqualTo(TransferStatus.DEBITED);
        assertThat(debitCommands(saga.id())).as("the debit step is over: never re-sent").isEqualTo(1);
    }

    // AC-008-02 (COMPENSATING: reversal CreditAccount to the source)
    @Test
    void compensatingWithoutReply_afterTimeout_resendsSameReversalToSource() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        toCompensating(commands, saga);
        UUID reversalOp = op(saga.id(), "reversal");
        ConsumerRecord<String, String> original = creditsWithOp(commands, saga, reversalOp).getFirst();
        assertThat(transfer(saga.id()).stepAttempts()).isEqualTo(1);

        advanceAndScan(FIRST);

        await().atMost(TIMEOUT).until(() -> creditsWithOp(commands, saga, reversalOp).size() >= 2);
        List<ConsumerRecord<String, String>> reversals = creditsWithOp(commands, saga, reversalOp);
        assertThat(reversals).hasSize(2);
        ConsumerRecord<String, String> resent = reversals.stream()
                .filter(r -> !messageId(r).equals(messageId(original))).findFirst().orElseThrow();
        assertThat(resent.key()).isEqualTo(original.key()).isEqualTo(saga.source());
        assertThat(payload(resent)).isEqualTo(payload(original));
        assertThat(payload(resent).get("entryType")).isEqualTo("TRANSFER_REVERSAL");
        assertEnvelope(resent, "CreditAccount.v1", saga.corr(), saga.id().toString(), "transfers.replies");
        assertThat(transfer(saga.id()).stepAttempts()).isEqualTo(2);
        assertThat(transfer(saga.id()).status()).isEqualTo(TransferStatus.COMPENSATING);
        assertThat(creditCommands(saga.id())).as("the credit step is over: never re-sent").isEqualTo(1);
        assertThat(transfer(saga.id()).failureReason()).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(transfer(saga.id()).compensated()).isFalse();
    }

    // -------------------------------------------------------------------------------------------- AC-008-03

    // AC-008-03: re-sends exactly at timeout(1)=10s, timeout(2)=20s, timeout(3)=30s (40s capped), never before
    @Test
    void backoff_resendsAtEachDeadlineWithMultiplierAndCap_neverBefore() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        Instant t0 = clock.instant();
        UUID id = saga.id();
        Duration millis = Duration.ofMillis(1);

        setAndScan(t0.plus(FIRST).minus(millis));
        assertThat(debitCommands(id)).as("1 ms before timeout(1)").isEqualTo(1);
        setAndScan(t0.plus(FIRST));
        assertThat(debitCommands(id)).as("at timeout(1)").isEqualTo(2);

        Instant t1 = t0.plus(FIRST);
        setAndScan(t1.plus(SECOND).minus(millis));
        assertThat(debitCommands(id)).as("1 ms before timeout(2)").isEqualTo(2);
        setAndScan(t1.plus(SECOND));
        assertThat(debitCommands(id)).as("at timeout(2)").isEqualTo(3);

        Instant t2 = t1.plus(SECOND);
        setAndScan(t2.plus(CAP).minus(millis));
        assertThat(debitCommands(id)).as("1 ms before timeout(3)=30s (cap)").isEqualTo(3);
        setAndScan(t2.plus(CAP));
        assertThat(debitCommands(id)).as("at timeout(3)").isEqualTo(4);

        // timeout(4) would be 80s without the cap: it is capped at 30s
        Instant t3 = t2.plus(CAP);
        setAndScan(t3.plus(CAP).minus(millis));
        assertThat(transfer(id).status()).as("1 ms before timeout(4) (capped)").isEqualTo(TransferStatus.PENDING);
        assertThat(debitCommands(id)).isEqualTo(4);
        setAndScan(t3.plus(CAP));
        assertThat(transfer(id).status()).as("at timeout(4) the attempts are over")
                .isEqualTo(TransferStatus.REQUIRES_ATTENTION);
        assertThat(debitCommands(id)).as("giving up sends nothing").isEqualTo(4);
    }

    // -------------------------------------------------------------------------------------------- AC-008-04

    // AC-008-04: after a re-send, the normal replies continue the saga: DEBITED + credit, then COMPLETED + event
    @Test
    void afterResend_normalRepliesCompleteTheSaga() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        Saga saga = newSaga(commands);
        advanceAndScan(FIRST);
        assertThat(debitCommands(saga.id())).isEqualTo(2);

        replyAndAwait(saga, "AccountDebited", "debit", null);
        awaitStatus(saga.id(), "DEBITED");
        awaitCommands(commands, saga, "CreditAccount.v1", 1);
        assertThat(transfer(saga.id()).stepAttempts()).as("a new step starts at attempt 1").isEqualTo(1);
        advanceAndScan(FIRST);
        assertThat(creditCommands(saga.id())).isEqualTo(2);
        replyAndAwait(saga, "AccountCredited", "credit", null);

        awaitStatus(saga.id(), "COMPLETED");
        List<ConsumerRecord<String, String>> completed = settledRecords(events, saga, "TransferCompleted.v1");
        assertThat(completed).hasSize(1);
        assertThat(completed.getFirst().key()).isEqualTo(saga.id().toString());
        assertThat(payload(completed.getFirst()).get("transferId")).isEqualTo(saga.id().toString());
        assertThat(recordsOf(events, saga, "TransferFailed.v1")).isEmpty();
        assertThat(transfer(saga.id()).nextTimeoutAt()).isNull();
    }

    // AC-008-04: the compensation path after re-sends: credit rejected -> reversal -> FAILED(compensated) + event
    @Test
    void afterResends_creditRejectedThenReversalCredited_failsCompensated() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        Saga saga = newSaga(commands);
        toDebited(commands, saga);
        advanceAndScan(FIRST);
        replyAndAwait(saga, "AccountCreditRejected", "credit", "ACCOUNT_NOT_FOUND");
        awaitStatus(saga.id(), "COMPENSATING");
        await().atMost(TIMEOUT).until(() -> reversalCommands(saga.id()) == 1);
        advanceAndScan(FIRST);
        assertThat(reversalCommands(saga.id())).isEqualTo(2);

        replyAndAwait(saga, "AccountCredited", "reversal", null);

        awaitStatus(saga.id(), "FAILED");
        assertThat(compensated(saga.id())).isTrue();
        List<ConsumerRecord<String, String>> failed = settledRecords(events, saga, "TransferFailed.v1");
        assertThat(failed).hasSize(1);
        assertThat(payload(failed.getFirst()).get("compensated")).isEqualTo(true);
        assertThat(payload(failed.getFirst()).get("reason")).isEqualTo("ACCOUNT_NOT_FOUND");
    }

    // AC-008-04: a debit rejection that arrives after a re-send fails the transfer, not compensated
    @Test
    void afterResend_debitRejected_failsNotCompensated() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        Saga saga = newSaga(commands);
        advanceAndScan(FIRST);

        replyAndAwait(saga, "AccountDebitRejected", "debit", "INSUFFICIENT_FUNDS");

        awaitStatus(saga.id(), "FAILED");
        assertThat(compensated(saga.id())).isFalse();
        assertThat(settledRecords(events, saga, "TransferFailed.v1")).hasSize(1);
        assertThat(creditCommands(saga.id())).isZero();
        assertThat(reversalCommands(saga.id())).isZero();
    }

    // -------------------------------------------------------------------------------------------- AC-008-05

    // AC-008-05 (DEBIT_TIMEOUT)
    @Test
    void pending_attemptsExhausted_requiresAttentionDebitTimeout_sendsAndPublishesNothing(CapturedOutput output)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        Saga saga = newSaga(commands);
        resendUntilLastAttempt(saga.id());
        int rowsBefore = outboxRowsOfSaga(saga.id());
        assertThat(debitCommands(saga.id())).isEqualTo(4);

        advanceAndScan(CAP);

        Transfer t = transfer(saga.id());
        assertThat(t.status()).isEqualTo(TransferStatus.REQUIRES_ATTENTION);
        assertThat(t.attentionReason()).isEqualTo(AttentionReason.DEBIT_TIMEOUT);
        assertThat(t.nextTimeoutAt()).isNull();
        assertThat(outboxRowsOfSaga(saga.id())).as("nothing is sent or published").isEqualTo(rowsBefore);
        assertThat(settledRecords(commands, saga, "DebitAccount.v1")).hasSize(4);
        events.drainToEnd();
        assertThat(recordsOf(events, saga)).isEmpty();
        assertThat(errorLineWith(output, saga.id().toString(), saga.corr())).isTrue();
        assertThat(errorLineWith(output, saga.id().toString(), "DEBIT_TIMEOUT")).isTrue();
        assertThat(status(saga.id())).isEqualTo("REQUIRES_ATTENTION");
    }

    // AC-008-05 (CREDIT_TIMEOUT): the debit may have been applied: no reversal is sent on a guess
    @Test
    void debited_attemptsExhausted_requiresAttentionCreditTimeout_noReversalNoEvent(CapturedOutput output)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        Saga saga = newSaga(commands);
        toDebited(commands, saga);
        resendUntilLastAttempt(saga.id());
        assertThat(creditCommands(saga.id())).isEqualTo(4);

        advanceAndScan(CAP);

        Transfer t = transfer(saga.id());
        assertThat(t.status()).isEqualTo(TransferStatus.REQUIRES_ATTENTION);
        assertThat(t.attentionReason()).isEqualTo(AttentionReason.CREDIT_TIMEOUT);
        assertThat(t.nextTimeoutAt()).isNull();
        assertThat(t.failureReason()).isNull();
        assertThat(t.compensated()).isFalse();
        assertThat(creditCommands(saga.id())).isEqualTo(4);
        assertThat(reversalCommands(saga.id())).isZero();
        assertThat(finalEvents(saga.id())).isZero();
        events.drainToEnd();
        assertThat(recordsOf(events, saga)).isEmpty();
        assertThat(errorLineWith(output, saga.id().toString(), saga.corr())).isTrue();
        assertThat(errorLineWith(output, saga.id().toString(), "CREDIT_TIMEOUT")).isTrue();
    }

    // AC-008-05 (REVERSAL_TIMEOUT): failureReason and compensated don't change
    @Test
    void compensating_attemptsExhausted_requiresAttentionReversalTimeout_keepsFailureReason(CapturedOutput output)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        Saga saga = newSaga(commands);
        toCompensating(commands, saga);
        resendUntilLastAttempt(saga.id());
        assertThat(reversalCommands(saga.id())).isEqualTo(4);

        advanceAndScan(CAP);

        Transfer t = transfer(saga.id());
        assertThat(t.status()).isEqualTo(TransferStatus.REQUIRES_ATTENTION);
        assertThat(t.attentionReason()).isEqualTo(AttentionReason.REVERSAL_TIMEOUT);
        assertThat(t.nextTimeoutAt()).isNull();
        assertThat(t.failureReason()).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(t.compensated()).isFalse();
        assertThat(reversalCommands(saga.id())).isEqualTo(4);
        assertThat(finalEvents(saga.id())).isZero();
        events.drainToEnd();
        assertThat(recordsOf(events, saga)).isEmpty();
        assertThat(errorLineWith(output, saga.id().toString(), saga.corr())).isTrue();
        assertThat(errorLineWith(output, saga.id().toString(), "REVERSAL_TIMEOUT")).isTrue();
    }

    // -------------------------------------------------------------------------------------------- AC-008-06

    // AC-008-06: a reply in time means no re-send, now or later; the next step has its own deadline
    @Test
    void transferThatGotItsReplyInTime_isNeverResent() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        clock.advance(Duration.ofSeconds(5));
        toDebited(commands, saga);

        advanceAndScan(Duration.ofSeconds(6)); // T+11s: the debit step's deadline passed, the credit step's did not

        assertThat(debitCommands(saga.id())).isEqualTo(1);
        assertThat(creditCommands(saga.id())).isEqualTo(1);
        assertThat(transfer(saga.id()).stepAttempts()).isEqualTo(1);
        assertThat(transfer(saga.id()).status()).isEqualTo(TransferStatus.DEBITED);
    }

    // AC-008-06: COMPLETED, FAILED (both ways) and REQUIRES_ATTENTION are never touched by the job
    @Test
    void transfersInFinalStates_areNeverTouchedByTheJob() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga completed = newSaga(commands);
        toDebited(commands, completed);
        replyAndAwait(completed, "AccountCredited", "credit", null);
        awaitStatus(completed.id(), "COMPLETED");

        Saga rejected = newSaga(commands);
        replyAndAwait(rejected, "AccountDebitRejected", "debit", "INSUFFICIENT_FUNDS");
        awaitStatus(rejected.id(), "FAILED");

        Saga compensated = newSaga(commands);
        toCompensating(commands, compensated);
        replyAndAwait(compensated, "AccountCredited", "reversal", null);
        awaitStatus(compensated.id(), "FAILED");

        Saga attention = newSaga(commands);
        toCompensating(commands, attention);
        replyAndAwait(attention, "AccountCreditRejected", "reversal", "ACCOUNT_NOT_FOUND");
        awaitStatus(attention.id(), "REQUIRES_ATTENTION");

        List<Saga> sagas = List.of(completed, rejected, compensated, attention);
        Map<UUID, Instant> updatedAt = new HashMap<>();
        Map<UUID, Integer> rows = new HashMap<>();
        for (Saga s : sagas) {
            updatedAt.put(s.id(), transfer(s.id()).updatedAt());
            rows.put(s.id(), outboxRowsOfSaga(s.id()));
            assertThat(transfer(s.id()).nextTimeoutAt()).as("final state has no deadline").isNull();
        }
        String[] before = sagas.stream().map(s -> status(s.id())).toArray(String[]::new);

        advanceAndScan(Duration.ofHours(1));
        advanceAndScan(Duration.ofHours(1));

        for (int i = 0; i < sagas.size(); i++) {
            Saga s = sagas.get(i);
            assertThat(status(s.id())).isEqualTo(before[i]);
            assertThat(transfer(s.id()).updatedAt()).isEqualTo(updatedAt.get(s.id()));
            assertThat(outboxRowsOfSaga(s.id())).as("no new message for a final transfer")
                    .isEqualTo(rows.get(s.id()));
        }
        assertThat(transfer(attention.id()).attentionReason()).isEqualTo(AttentionReason.REVERSAL_REJECTED);
    }

    // AC-008-06: once it gave up, the transfer is final: later scans do nothing
    @Test
    void transferThatGaveUp_isNotTouchedByLaterScans() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        giveUp(saga.id());
        int rows = outboxRowsOfSaga(saga.id());
        Instant updatedAt = transfer(saga.id()).updatedAt();

        advanceAndScan(Duration.ofHours(2));
        advanceAndScan(Duration.ofHours(2));

        assertThat(transfer(saga.id()).status()).isEqualTo(TransferStatus.REQUIRES_ATTENTION);
        assertThat(transfer(saga.id()).updatedAt()).isEqualTo(updatedAt);
        assertThat(outboxRowsOfSaga(saga.id())).isEqualTo(rows);
    }

    // -------------------------------------------------------------------------------------------- AC-008-08

    // AC-008-08: both the original reply and the one caused by the re-send arrive (different messageId)
    @Test
    void duplicateDebitedReplyCausedByResend_isIgnored() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        Saga saga = newSaga(commands);
        advanceAndScan(FIRST);

        replyAndAwait(saga, "AccountDebited", "debit", null);
        awaitStatus(saga.id(), "DEBITED");
        Instant updatedAt = transfer(saga.id()).updatedAt();
        String second = replyAndAwait(saga, "AccountDebited", "debit", null);
        String third = replyAndAwait(saga, "AccountDebited", "debit", null);

        assertThat(second).isNotEqualTo(third);
        assertThat(settledRecords(commands, saga, "CreditAccount.v1")).hasSize(1);
        assertThat(creditCommands(saga.id())).isEqualTo(1);
        assertThat(transfer(saga.id()).status()).isEqualTo(TransferStatus.DEBITED);
        assertThat(transfer(saga.id()).updatedAt()).as("no second transition").isEqualTo(updatedAt);
        assertThat(transfer(saga.id()).stepAttempts()).isEqualTo(1);
        assertThat(finalEvents(saga.id())).isZero();
        events.drainToEnd();
        assertThat(recordsOf(events, saga)).isEmpty();
    }

    // AC-008-08: duplicate AccountCredited -> one TransferCompleted
    @Test
    void duplicateCreditedReplyCausedByResend_publishesOneTransferCompleted() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        Saga saga = newSaga(commands);
        toDebited(commands, saga);
        advanceAndScan(FIRST);
        assertThat(creditCommands(saga.id())).isEqualTo(2);

        replyAndAwait(saga, "AccountCredited", "credit", null);
        replyAndAwait(saga, "AccountCredited", "credit", null);

        awaitStatus(saga.id(), "COMPLETED");
        assertThat(settledRecords(events, saga, "TransferCompleted.v1")).hasSize(1);
        assertThat(finalEvents(saga.id())).isEqualTo(1);
        assertThat(recordsOf(events, saga, "TransferFailed.v1")).isEmpty();
    }

    // AC-008-08: duplicate reversal reply -> one TransferFailed
    @Test
    void duplicateReversalCreditedReplyCausedByResend_publishesOneTransferFailed() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        Saga saga = newSaga(commands);
        toCompensating(commands, saga);
        advanceAndScan(FIRST);
        assertThat(reversalCommands(saga.id())).isEqualTo(2);

        replyAndAwait(saga, "AccountCredited", "reversal", null);
        replyAndAwait(saga, "AccountCredited", "reversal", null);

        awaitStatus(saga.id(), "FAILED");
        assertThat(settledRecords(events, saga, "TransferFailed.v1")).hasSize(1);
        assertThat(finalEvents(saga.id())).isEqualTo(1);
    }

    // -------------------------------------------------------------------------------------------- AC-008-09

    // AC-008-09: AccountDebited after DEBIT_TIMEOUT
    @Test
    void debitedReplyAfterDebitTimeout_changesNothingAndLogsError(CapturedOutput output) throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        giveUp(saga.id());
        int rows = outboxRowsOfSaga(saga.id());

        replyAndAwait(saga, "AccountDebited", "debit", null);

        assertThat(transfer(saga.id()).status()).isEqualTo(TransferStatus.REQUIRES_ATTENTION);
        assertThat(transfer(saga.id()).attentionReason()).isEqualTo(AttentionReason.DEBIT_TIMEOUT);
        assertThat(creditCommands(saga.id())).isZero();
        assertThat(outboxRowsOfSaga(saga.id())).isEqualTo(rows);
        assertThat(errorLineWith(output, saga.id().toString(), op(saga.id(), "debit").toString(),
                "AccountDebited", saga.corr())).as("ERROR with transferId, operationId, reply type, correlationId")
                .isTrue();
    }

    // AC-008-09: AccountCredited after CREDIT_TIMEOUT must not complete the transfer
    @Test
    void creditedReplyAfterCreditTimeout_doesNotCompleteAndLogsError(CapturedOutput output) throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        toDebited(commands, saga);
        giveUp(saga.id());

        replyAndAwait(saga, "AccountCredited", "credit", null);

        assertThat(transfer(saga.id()).status()).isEqualTo(TransferStatus.REQUIRES_ATTENTION);
        assertThat(transfer(saga.id()).attentionReason()).isEqualTo(AttentionReason.CREDIT_TIMEOUT);
        assertThat(finalEvents(saga.id())).isZero();
        assertThat(errorLineWith(output, saga.id().toString(), op(saga.id(), "credit").toString(),
                "AccountCredited", saga.corr())).isTrue();
    }

    // AC-008-09: AccountCreditRejected after CREDIT_TIMEOUT must not start a reversal
    @Test
    void creditRejectedReplyAfterCreditTimeout_doesNotStartReversalAndLogsError(CapturedOutput output)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        toDebited(commands, saga);
        giveUp(saga.id());

        replyAndAwait(saga, "AccountCreditRejected", "credit", "ACCOUNT_NOT_FOUND");

        assertThat(transfer(saga.id()).status()).isEqualTo(TransferStatus.REQUIRES_ATTENTION);
        assertThat(transfer(saga.id()).attentionReason()).isEqualTo(AttentionReason.CREDIT_TIMEOUT);
        assertThat(reversalCommands(saga.id())).isZero();
        assertThat(errorLineWith(output, saga.id().toString(), op(saga.id(), "credit").toString(),
                "AccountCreditRejected", saga.corr())).isTrue();
    }

    // AC-008-09: AccountCredited (reversal) after REVERSAL_TIMEOUT
    @Test
    void reversalCreditedReplyAfterReversalTimeout_changesNothingAndLogsError(CapturedOutput output)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        toCompensating(commands, saga);
        giveUp(saga.id());

        replyAndAwait(saga, "AccountCredited", "reversal", null);

        assertThat(transfer(saga.id()).status()).isEqualTo(TransferStatus.REQUIRES_ATTENTION);
        assertThat(transfer(saga.id()).attentionReason()).isEqualTo(AttentionReason.REVERSAL_TIMEOUT);
        assertThat(transfer(saga.id()).compensated()).isFalse();
        assertThat(finalEvents(saga.id())).isZero();
        assertThat(errorLineWith(output, saga.id().toString(), op(saga.id(), "reversal").toString(),
                "AccountCredited", saga.corr())).isTrue();
    }

    // -------------------------------------------------------------------------------------------- AC-008-10

    // AC-008-10: a rejected reversal still ends in REQUIRES_ATTENTION with REVERSAL_REJECTED; no deadline, no re-send
    @Test
    void reversalRejected_stillRequiresAttentionWithReversalRejected_andIsNotResentLater() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        Saga saga = newSaga(commands);
        toCompensating(commands, saga);

        replyAndAwait(saga, "AccountCreditRejected", "reversal", "ACCOUNT_NOT_FOUND");

        awaitStatus(saga.id(), "REQUIRES_ATTENTION");
        Transfer t = transfer(saga.id());
        assertThat(t.attentionReason()).isEqualTo(AttentionReason.REVERSAL_REJECTED);
        assertThat(t.nextTimeoutAt()).isNull();
        assertThat(t.failureReason()).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(finalEvents(saga.id())).as("D-004-07: no event").isZero();
        int rows = outboxRowsOfSaga(saga.id());

        advanceAndScan(Duration.ofHours(1));

        assertThat(outboxRowsOfSaga(saga.id())).isEqualTo(rows);
        assertThat(transfer(saga.id()).attentionReason()).isEqualTo(AttentionReason.REVERSAL_REJECTED);
        events.drainToEnd();
        assertThat(recordsOf(events, saga)).isEmpty();
    }

    // -------------------------------------------------------------------------------------------- AC-008-11

    // AC-008-11: a transfer whose handling blows up does not stop the others in the batch
    @Test
    void oneFailingTransferInTheBatch_doesNotStopTheOthers() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga bad = newSaga(commands);
        clock.advance(Duration.ofSeconds(1));
        Saga goodOne = newSaga(commands);
        clock.advance(Duration.ofSeconds(1));
        Saga goodTwo = newSaga(commands);
        // the oldest deadline (first in the batch) cannot be loaded: its currency is not a valid one
        jdbc.update("update transfer set currency = 'XXX' where id = ?", bad.id());
        try {
            advanceAndScan(CAP);

            assertThat(debitCommands(goodOne.id())).as("handled after the failing one").isEqualTo(2);
            assertThat(debitCommands(goodTwo.id())).isEqualTo(2);
            assertThat(transfer(goodOne.id()).stepAttempts()).isEqualTo(2);
            assertThat(transfer(goodTwo.id()).stepAttempts()).isEqualTo(2);
            assertThat(debitCommands(bad.id())).as("the failing one was rolled back").isEqualTo(1);
        } finally {
            jdbc.update("update transfer set currency = 'ARS' where id = ?", bad.id());
        }
    }

    // -------------------------------------------------------------------------------------------- AC-008-12

    // AC-008-12: the REST body (single and list) does not expose the new fields; a transfer that gave up is
    // REQUIRES_ATTENTION
    @Test
    void rest_doesNotExposeTimeoutFields_andShowsRequiresAttentionAfterGivingUp() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        MvcResult fresh = getJson("/api/transfers/" + saga.id(), saga.sender());
        assertThat(fresh.getResponse().getStatus()).isEqualTo(200);
        Set<String> expectedKeys = body(fresh).keySet();

        advanceAndScan(FIRST);
        MvcResult resent = getJson("/api/transfers/" + saga.id(), saga.sender());
        assertThat(body(resent).keySet()).isEqualTo(expectedKeys);
        assertThat(body(resent).get("status")).isEqualTo("PENDING");

        advanceAndScan(CAP); // attempt 3
        advanceAndScan(CAP); // attempt 4
        advanceAndScan(CAP); // gives up

        MvcResult gaveUp = getJson("/api/transfers/" + saga.id(), saga.sender());
        assertThat(gaveUp.getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> one = body(gaveUp);
        assertThat(one.get("status")).isEqualTo("REQUIRES_ATTENTION");
        assertThat(one.keySet()).isEqualTo(expectedKeys);
        assertThat(one.keySet()).doesNotContain("stepAttempts", "nextTimeoutAt", "attentionReason", "correlationId");
        assertThat(one.get("failureReason")).isNull();

        MvcResult list = getJson("/api/transfers", saga.sender());
        assertThat(list.getResponse().getStatus()).isEqualTo(200);
        String raw = list.getResponse().getContentAsString();
        assertThat(raw).doesNotContain("stepAttempts", "nextTimeoutAt", "attentionReason", "DEBIT_TIMEOUT",
                "step_attempts", "next_timeout_at");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> content = (List<Map<String, Object>>) body(list).get("content");
        Map<String, Object> listed = content.stream().filter(m -> saga.id().toString().equals(m.get("id")))
                .findFirst().orElseThrow();
        assertThat(listed.get("status")).isEqualTo("REQUIRES_ATTENTION");
        assertThat(listed.keySet()).isEqualTo(expectedKeys);
    }
}
