package com.homebanking.transfers.it;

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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The saga of docs/EVENTS.md driven by simulated replies of accounts-service. */
@ExtendWith(OutputCaptureExtension.class)
class TransferSagaIntegrationTest extends TransfersIntegrationTestSupport {

    // ------------------------------------------------------------------ AC-004-03

    // AC-004-03, AC-004-13
    @Test
    void accountDebited_movesToDebitedAndSendsExactlyOneCreditToTheDestination() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);

        String replyId = reply(saga, "AccountDebited", op(saga.id(), "debit"), saga.source(), null);
        awaitStatus(saga.id(), "DEBITED");

        List<ConsumerRecord<String, String>> credits = awaitCommands(commands, saga, "CreditAccount.v1", 1);
        assertThat(settledRecords(commands, saga, "CreditAccount.v1")).hasSize(1);
        ConsumerRecord<String, String> credit = credits.getFirst();
        assertThat(credit.key()).isEqualTo(saga.destination());
        Map<String, Object> payload = json(credit.value());
        assertThat(payload.keySet()).containsOnly("operationId", "sagaId", "accountNumber", "amount", "currency",
                "entryType", "description");   // no requestedBy: credits carry no ownership check
        assertThat(payload.get("operationId")).isEqualTo(op(saga.id(), "credit").toString());
        assertThat(payload.get("sagaId")).isEqualTo(saga.id().toString());
        assertThat(payload.get("accountNumber")).isEqualTo(saga.destination());
        assertThat(payload.get("amount")).isEqualTo("100.00");
        assertThat(payload.get("currency")).isEqualTo("ARS");
        assertThat(payload.get("entryType")).isEqualTo("TRANSFER_IN");
        assertThat(payload.get("description")).isNotNull();
        // AC-004-13: correlation of the POST, causation = the reply that caused it
        assertEnvelope(credit, "CreditAccount.v1", saga.corr(), replyId, REPLIES);
    }

    // ------------------------------------------------------------------ AC-004-04

    // AC-004-04, AC-004-13
    @Test
    void accountCredited_forCreditStep_completesAndPublishesTransferCompleted() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        Saga saga = newSaga(commands);
        toDebited(commands, saga);

        String replyId = reply(saga, "AccountCredited", op(saga.id(), "credit"), saga.destination(), null);
        awaitStatus(saga.id(), "COMPLETED");

        await(events, saga, "TransferCompleted.v1");
        assertThat(settledRecords(events, saga, "TransferCompleted.v1")).hasSize(1);
        assertThat(recordsOf(events, saga, "TransferFailed.v1")).isEmpty();
        ConsumerRecord<String, String> completed = recordsOf(events, saga, "TransferCompleted.v1").getFirst();
        assertThat(completed.key()).isEqualTo(saga.id().toString());
        Map<String, Object> payload = json(completed.value());
        assertThat(payload).containsOnlyKeys("transferId", "sourceAccountNumber", "destinationAccountNumber",
                "amount", "currency", "completedAt");
        assertThat(payload.get("transferId")).isEqualTo(saga.id().toString());
        assertThat(payload.get("sourceAccountNumber")).isEqualTo(saga.source());
        assertThat(payload.get("destinationAccountNumber")).isEqualTo(saga.destination());
        assertThat(payload.get("amount")).isEqualTo("100.00");
        assertThat(payload.get("currency")).isEqualTo("ARS");
        assertThat(java.time.Instant.parse((String) payload.get("completedAt"))).isNotNull();
        assertEnvelope(completed, "TransferCompleted.v1", saga.corr(), replyId, null);
        assertThat(failureReason(saga.id())).isNull();
        assertThat(compensated(saga.id())).isFalse();
        assertThat(settledRecords(commands, saga, "CreditAccount.v1")).hasSize(1);   // no reversal
        assertThat(body(getJson("/api/transfers/" + saga.id(), saga.sender())).get("status")).isEqualTo("COMPLETED");
    }

    private void await(KafkaTestConsumer consumer, Saga saga, String type) {
        org.awaitility.Awaitility.await().atMost(TIMEOUT).pollInterval(java.time.Duration.ofMillis(50))
                .until(() -> !recordsOf(consumer, saga, type).isEmpty());
    }

    // ------------------------------------------------------------------ AC-004-05

    // AC-004-05, AC-004-13
    @Test
    void accountDebitRejected_insufficientFunds_failsWithoutCompensationAndSendsNoCredit() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Saga saga = newSaga(commands);

        String replyId = reply(saga, "AccountDebitRejected", op(saga.id(), "debit"), saga.source(),
                "INSUFFICIENT_FUNDS");
        awaitStatus(saga.id(), "FAILED");

        assertThat(failureReason(saga.id())).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(compensated(saga.id())).isFalse();
        await(events, saga, "TransferFailed.v1");
        ConsumerRecord<String, String> failed = recordsOf(events, saga, "TransferFailed.v1").getFirst();
        assertThat(failed.key()).isEqualTo(saga.id().toString());
        Map<String, Object> payload = json(failed.value());
        assertThat(payload).containsOnlyKeys("transferId", "sourceAccountNumber", "destinationAccountNumber",
                "amount", "currency", "reason", "compensated", "failedAt");
        assertThat(payload.get("transferId")).isEqualTo(saga.id().toString());
        assertThat(payload.get("amount")).isEqualTo("100.00");
        assertThat(payload.get("reason")).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(payload.get("compensated")).isEqualTo(false);
        assertEnvelope(failed, "TransferFailed.v1", saga.corr(), replyId, null);
        assertThat(settledRecords(events, saga, "TransferFailed.v1")).hasSize(1);
        assertThat(recordsOf(events, saga, "TransferCompleted.v1")).isEmpty();
        assertThat(settledRecords(commands, saga, "CreditAccount.v1")).isEmpty();
        // a business rejection is a normal outcome, never a DLT record
        dlt.drainToEnd();
        assertThat(dlt.records()).noneMatch(r -> saga.id().toString().equals(r.key()));
        // D-004-10: the sender sees the reason, the receiver only the status
        assertThat(body(getJson("/api/transfers/" + saga.id(), saga.sender())).get("failureReason"))
                .isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(body(getJson("/api/transfers/" + saga.id(), saga.receiver())).get("failureReason")).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACCOUNT_NOT_FOUND", "NOT_ACCOUNT_OWNER", "CURRENCY_MISMATCH"})
    void accountDebitRejected_otherReasons_failWithThatReason(String reason) throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);

        reply(saga, "AccountDebitRejected", op(saga.id(), "debit"), saga.source(), reason);
        awaitStatus(saga.id(), "FAILED");

        assertThat(failureReason(saga.id())).isEqualTo(reason);
        assertThat(compensated(saga.id())).isFalse();
        assertThat(settledRecords(commands, saga, "CreditAccount.v1")).isEmpty();
    }

    // ------------------------------------------------------------------ AC-004-06

    // AC-004-06, AC-004-13
    @Test
    void accountCreditRejected_movesToCompensatingAndSendsReversalToSource_thenCreditedFailsCompensated()
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        Saga saga = newSaga(commands);
        toDebited(commands, saga);

        String rejectedId = reply(saga, "AccountCreditRejected", op(saga.id(), "credit"), saga.destination(),
                "ACCOUNT_NOT_FOUND");
        awaitStatus(saga.id(), "COMPENSATING");

        List<ConsumerRecord<String, String>> credits = awaitCommands(commands, saga, "CreditAccount.v1", 2);
        assertThat(settledRecords(commands, saga, "CreditAccount.v1")).hasSize(2);
        ConsumerRecord<String, String> reversal = credits.stream()
                .filter(r -> json(r.value()).get("entryType").equals("TRANSFER_REVERSAL")).findFirst().orElseThrow();
        assertThat(reversal.key()).isEqualTo(saga.source());
        Map<String, Object> payload = json(reversal.value());
        assertThat(payload.get("operationId")).isEqualTo(op(saga.id(), "reversal").toString());
        assertThat(payload.get("accountNumber")).isEqualTo(saga.source());
        assertThat(payload.get("amount")).isEqualTo("100.00");
        assertThat(payload.get("currency")).isEqualTo("ARS");
        assertThat(payload.get("sagaId")).isEqualTo(saga.id().toString());
        assertEnvelope(reversal, "CreditAccount.v1", saga.corr(), rejectedId, REPLIES);
        assertThat(recordsOf(events, saga)).isEmpty();   // nothing final yet

        String creditedId = reply(saga, "AccountCredited", op(saga.id(), "reversal"), saga.source(), null);
        awaitStatus(saga.id(), "FAILED");

        assertThat(compensated(saga.id())).isTrue();
        assertThat(failureReason(saga.id())).isEqualTo("ACCOUNT_NOT_FOUND");
        await(events, saga, "TransferFailed.v1");
        ConsumerRecord<String, String> failed = recordsOf(events, saga, "TransferFailed.v1").getFirst();
        Map<String, Object> failedPayload = json(failed.value());
        assertThat(failedPayload.get("compensated")).isEqualTo(true);
        assertThat(failedPayload.get("reason")).isEqualTo("ACCOUNT_NOT_FOUND");
        assertEnvelope(failed, "TransferFailed.v1", saga.corr(), creditedId, null);
        assertThat(settledRecords(events, saga, "TransferFailed.v1")).hasSize(1);
        assertThat(recordsOf(events, saga, "TransferCompleted.v1")).isEmpty();
    }

    // ------------------------------------------------------------------ AC-004-07

    // AC-004-07
    @Test
    void reversalRejected_requiresAttentionAndLogsErrorWithTransferIdAndCorrelationId(CapturedOutput output)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        toCompensating(commands, saga);

        reply(saga, "AccountCreditRejected", op(saga.id(), "reversal"), saga.source(), "ACCOUNT_NOT_FOUND");
        awaitStatus(saga.id(), "REQUIRES_ATTENTION");

        org.awaitility.Awaitility.await().atMost(TIMEOUT).untilAsserted(() ->
                assertThat(output.getAll().lines()
                        .filter(l -> l.contains("ERROR") && l.contains(saga.id().toString()))
                        .anyMatch(l -> l.contains(saga.corr()))).as("ERROR line with transferId and correlationId").isTrue());
        assertThat(settledRecords(commands, saga, "CreditAccount.v1")).hasSize(2);   // no further commands
        assertThat(body(getJson("/api/transfers/" + saga.id(), saga.sender())).get("status"))
                .isEqualTo("REQUIRES_ATTENTION");
    }

    // ------------------------------------------------------------------ AC-004-08 / D-004-05

    // AC-004-08, D-004-05
    @Test
    void duplicateReplies_sameMessageIdOrSameContentNewMessageId_applyOnceAndSendNothingTwice() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Saga saga = newSaga(commands);
        String debitedId = UUID.randomUUID().toString();

        // AccountDebited three times: same messageId twice + same content with a new messageId
        replyWithMessageId(saga, debitedId, "AccountDebited", op(saga.id(), "debit"), saga.source(), null);
        replyWithMessageId(saga, debitedId, "AccountDebited", op(saga.id(), "debit"), saga.source(), null);
        String debitedAgain = reply(saga, "AccountDebited", op(saga.id(), "debit"), saga.source(), null);
        awaitStatus(saga.id(), "DEBITED");
        awaitProcessed(debitedAgain);

        // AccountCredited three times
        String creditedId = UUID.randomUUID().toString();
        replyWithMessageId(saga, creditedId, "AccountCredited", op(saga.id(), "credit"), saga.destination(), null);
        replyWithMessageId(saga, creditedId, "AccountCredited", op(saga.id(), "credit"), saga.destination(), null);
        String creditedAgain = reply(saga, "AccountCredited", op(saga.id(), "credit"), saga.destination(), null);
        awaitStatus(saga.id(), "COMPLETED");
        awaitProcessed(creditedAgain);

        assertThat(settledRecords(commands, saga, "CreditAccount.v1")).hasSize(1);
        assertThat(settledRecords(commands, saga, "DebitAccount.v1")).hasSize(1);
        assertThat(settledRecords(events, saga, "TransferCompleted.v1")).hasSize(1);
        assertThat(settledRecords(events, saga, "TransferFailed.v1")).isEmpty();
        dlt.drainToEnd();
        assertThat(dlt.records()).noneMatch(r -> saga.id().toString().equals(r.key()));
    }

    // AC-004-08: duplicates on the failure/compensation branch
    @Test
    void duplicateRejectionAndReversalReplies_applyOnce() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        Saga saga = newSaga(commands);
        toDebited(commands, saga);
        String rejected = UUID.randomUUID().toString();
        for (int i = 0; i < 3; i++) {
            replyWithMessageId(saga, rejected, "AccountCreditRejected", op(saga.id(), "credit"), saga.destination(),
                    "ACCOUNT_NOT_FOUND");
        }
        String rejectedNew = reply(saga, "AccountCreditRejected", op(saga.id(), "credit"), saga.destination(),
                "ACCOUNT_NOT_FOUND");
        awaitStatus(saga.id(), "COMPENSATING");
        awaitProcessed(rejectedNew);

        String credited = UUID.randomUUID().toString();
        for (int i = 0; i < 3; i++) {
            replyWithMessageId(saga, credited, "AccountCredited", op(saga.id(), "reversal"), saga.source(), null);
        }
        String creditedNew = reply(saga, "AccountCredited", op(saga.id(), "reversal"), saga.source(), null);
        awaitStatus(saga.id(), "FAILED");
        awaitProcessed(creditedNew);

        assertThat(settledRecords(commands, saga, "CreditAccount.v1")).hasSize(2);   // credit + one reversal
        assertThat(settledRecords(events, saga, "TransferFailed.v1")).hasSize(1);
        assertThat(compensated(saga.id())).isTrue();
    }

    @Test
    void duplicateDebitRejected_failsOnceAndPublishesOneTransferFailed() throws Exception {
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        String id = UUID.randomUUID().toString();
        for (int i = 0; i < 3; i++) {
            replyWithMessageId(saga, id, "AccountDebitRejected", op(saga.id(), "debit"), saga.source(),
                    "INSUFFICIENT_FUNDS");
        }
        String again = reply(saga, "AccountDebitRejected", op(saga.id(), "debit"), saga.source(),
                "INSUFFICIENT_FUNDS");
        awaitStatus(saga.id(), "FAILED");
        awaitProcessed(again);

        assertThat(settledRecords(events, saga, "TransferFailed.v1")).hasSize(1);
    }

    // ------------------------------------------------------------------ AC-004-09 / D-004-05

    // AC-004-09, D-004-05: every reply for every step arriving after a final state is ignored (no DLT, no messages)
    @Test
    void lateRepliesAfterFinalStates_areIgnored_neverDeadLettered_andChangeNothing() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);

        Saga completed = newSaga(commands);
        toDebited(commands, completed);
        reply(completed, "AccountCredited", op(completed.id(), "credit"), completed.destination(), null);
        awaitStatus(completed.id(), "COMPLETED");

        Saga failed = newSaga(commands);
        reply(failed, "AccountDebitRejected", op(failed.id(), "debit"), failed.source(), "INSUFFICIENT_FUNDS");
        awaitStatus(failed.id(), "FAILED");

        Saga compensatedFailed = newSaga(commands);
        toCompensating(commands, compensatedFailed);
        reply(compensatedFailed, "AccountCredited", op(compensatedFailed.id(), "reversal"),
                compensatedFailed.source(), null);
        awaitStatus(compensatedFailed.id(), "FAILED");

        Saga attention = newSaga(commands);
        toCompensating(commands, attention);
        reply(attention, "AccountCreditRejected", op(attention.id(), "reversal"), attention.source(), "X");
        awaitStatus(attention.id(), "REQUIRES_ATTENTION");

        for (Saga saga : List.of(completed, failed, compensatedFailed, attention)) {
            String statusBefore = status(saga.id());
            String reasonBefore = failureReason(saga.id());
            boolean compBefore = compensated(saga.id());
            int commandsBefore = settledRecords(commands, saga, "CreditAccount.v1").size()
                    + settledRecords(commands, saga, "DebitAccount.v1").size();
            int eventsBefore = recordsOf(events, saga).size();
            String last = null;
            for (String type : List.of("AccountDebited", "AccountDebitRejected", "AccountCredited",
                    "AccountCreditRejected")) {
                for (String step : List.of("debit", "credit", "reversal")) {
                    last = replyAndAwait(saga, type, step, "INSUFFICIENT_FUNDS");
                }
            }
            assertThat(last).isNotNull();
            assertThat(status(saga.id())).isEqualTo(statusBefore);
            assertThat(failureReason(saga.id())).isEqualTo(reasonBefore);
            assertThat(compensated(saga.id())).isEqualTo(compBefore);
            assertThat(settledRecords(commands, saga, "CreditAccount.v1").size()
                    + settledRecords(commands, saga, "DebitAccount.v1").size()).isEqualTo(commandsBefore);
            awaitOutboxDrained();
            events.drainToEnd();
            assertThat(recordsOf(events, saga)).hasSize(eventsBefore);
        }
        dlt.drainToEnd();
        for (Saga saga : List.of(completed, failed, compensatedFailed, attention)) {
            assertThat(dlt.records()).noneMatch(r -> saga.id().toString().equals(r.key()));
        }
    }

    // AC-004-09: out of order inside the saga (a reply of a later step arrives first), and the saga still works
    @Test
    void outOfOrderReplies_areIgnored_andTheNextValidReplyStillWorks() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Saga saga = newSaga(commands);

        // PENDING: credit/reversal replies make no sense yet
        replyAndAwait(saga, "AccountCredited", "credit", null);
        replyAndAwait(saga, "AccountCreditRejected", "credit", "ACCOUNT_NOT_FOUND");
        replyAndAwait(saga, "AccountCredited", "reversal", null);
        replyAndAwait(saga, "AccountCreditRejected", "reversal", "ACCOUNT_NOT_FOUND");
        assertThat(status(saga.id())).isEqualTo("PENDING");
        assertThat(settledRecords(commands, saga, "CreditAccount.v1")).isEmpty();

        toDebited(commands, saga);   // the valid reply still works

        // DEBITED: a debit reply again, or a reversal reply, is ignored
        replyAndAwait(saga, "AccountDebitRejected", "debit", "INSUFFICIENT_FUNDS");
        replyAndAwait(saga, "AccountCredited", "reversal", null);
        replyAndAwait(saga, "AccountCreditRejected", "reversal", "ACCOUNT_NOT_FOUND");
        assertThat(status(saga.id())).isEqualTo("DEBITED");

        reply(saga, "AccountCredited", op(saga.id(), "credit"), saga.destination(), null);
        awaitStatus(saga.id(), "COMPLETED");
        assertThat(settledRecords(commands, saga, "CreditAccount.v1")).hasSize(1);
        dlt.drainToEnd();
        assertThat(dlt.records()).noneMatch(r -> saga.id().toString().equals(r.key()));
    }

    // ------------------------------------------------------------------ D-004-04

    // D-004-04: a late AccountCredited of the credit step while COMPENSATING is not the reversal's
    @Test
    void lateCreditStepAccountCredited_whileCompensating_isIgnoredNotTakenAsReversal() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Saga saga = newSaga(commands);
        toCompensating(commands, saga);

        replyAndAwait(saga, "AccountCredited", "credit", null);

        assertThat(status(saga.id())).isEqualTo("COMPENSATING");
        assertThat(compensated(saga.id())).isFalse();
        assertThat(settledRecords(events, saga, "TransferFailed.v1")).isEmpty();
        assertThat(settledRecords(commands, saga, "CreditAccount.v1")).hasSize(2);

        // the real reversal reply is still processed afterwards
        reply(saga, "AccountCredited", op(saga.id(), "reversal"), saga.source(), null);
        awaitStatus(saga.id(), "FAILED");
        assertThat(compensated(saga.id())).isTrue();
        assertThat(settledRecords(events, saga, "TransferFailed.v1")).hasSize(1);
        dlt.drainToEnd();
        assertThat(dlt.records()).noneMatch(r -> saga.id().toString().equals(r.key()));
    }

    // D-004-04: a credit-step rejection while COMPENSATING is not the reversal's rejection
    @Test
    void lateCreditStepRejection_whileCompensating_isIgnoredNotTakenAsReversalRejection() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        toCompensating(commands, saga);

        replyAndAwait(saga, "AccountCreditRejected", "credit", "ACCOUNT_NOT_FOUND");

        assertThat(status(saga.id())).isEqualTo("COMPENSATING");
        assertThat(settledRecords(commands, saga, "CreditAccount.v1")).hasSize(2);
    }

    // D-004-04: a reversal-step reply while DEBITED is not the credit step's
    @Test
    void reversalStepReplies_whileDebited_areIgnoredNotTakenAsCreditStep() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        toDebited(commands, saga);

        replyAndAwait(saga, "AccountCredited", "reversal", null);
        replyAndAwait(saga, "AccountCreditRejected", "reversal", "ACCOUNT_NOT_FOUND");

        assertThat(status(saga.id())).isEqualTo("DEBITED");
        assertThat(settledRecords(commands, saga, "CreditAccount.v1")).hasSize(1);
    }

    // D-004-04: a reply with an operationId that belongs to no step of this transfer is ignored
    @Test
    void replyWithForeignOperationId_isIgnored() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        toDebited(commands, saga);

        String id = reply(saga, "AccountCredited", UUID.randomUUID(), saga.destination(), null);
        awaitProcessed(id);

        assertThat(status(saga.id())).isEqualTo("DEBITED");
    }

    // ------------------------------------------------------------------ AC-004-10 / D-004-03

    // AC-004-10, D-004-03
    @ParameterizedTest
    @ValueSource(strings = {"AccountDebited", "AccountDebitRejected", "AccountCredited", "AccountCreditRejected"})
    void replyWithUnknownSagaId_goesStraightToTheDltWithoutRetries_andConsumerKeepsWorking(String type)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Saga real = newSaga(commands);
        UUID unknown = UUID.randomUUID();
        String key = unknown.toString();
        Saga ghost = new Saga(unknown, UUID.randomUUID(), UUID.randomUUID(), newAccountNumber(), newAccountNumber(),
                UUID.randomUUID().toString());
        int transfers = count("transfer");

        replyWithMessageId(ghost, UUID.randomUUID().toString(), type, op(unknown, "debit"), ghost.source(),
                "INSUFFICIENT_FUNDS");

        ConsumerRecord<String, String> dead = dlt.awaitRecord(key, TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, REPLIES, key, dead);
        assertThat(count("transfer")).isEqualTo(transfers);   // nothing was created
        // the consumer is not poisoned: the next valid reply is applied
        toDebited(commands, real);
        assertThat(status(real.id())).isEqualTo("DEBITED");
    }

    // AC-004-10: invalid messages on transfers.replies (not JSON, unknown type) are poison -> DLT
    @Test
    void poisonMessageOnReplies_goesToDlt_andNextValidReplyStillWorks() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Saga saga = newSaga(commands);
        String key = UUID.randomUUID().toString();

        KafkaTestProducer.send(broker, REPLIES, key, "{ this is not json",
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), "AccountDebited.v1", "corr-poison"));

        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, REPLIES, key, dlt.awaitRecord(key, TIMEOUT));
        toDebited(commands, saga);
    }

    // ------------------------------------------------------------------ AC-004-13

    // AC-004-13: the correlation id of the POST is on every message of the saga, causation chain follows the replies
    @Test
    void correlationIdOfThePost_isOnEveryMessageOfTheCompensationSaga_withCausationChain() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        Saga saga = newSaga(commands);
        String debited = toDebited(commands, saga);
        String rejected = reply(saga, "AccountCreditRejected", op(saga.id(), "credit"), saga.destination(), "X");
        awaitStatus(saga.id(), "COMPENSATING");
        awaitCommands(commands, saga, "CreditAccount.v1", 2);
        String credited = reply(saga, "AccountCredited", op(saga.id(), "reversal"), saga.source(), null);
        awaitStatus(saga.id(), "FAILED");
        await(events, saga, "TransferFailed.v1");

        List<ConsumerRecord<String, String>> all = new java.util.ArrayList<>(recordsOf(commands, saga));
        all.addAll(recordsOf(events, saga));
        assertThat(all).hasSize(4);   // debit, credit, reversal, failed
        assertThat(all).allSatisfy(r ->
                assertThat(KafkaTestConsumer.headers(r).get("correlationId")).isEqualTo(saga.corr()));
        List<String> causations = all.stream().map(r -> KafkaTestConsumer.headers(r).get("causationId")).toList();
        assertThat(causations).contains(debited, rejected, credited);
    }

    // ------------------------------------------------------------------ logs

    @Test
    void sagaLogs_doNotContainDescriptionOrUserIds(CapturedOutput output) throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        UUID sender = UUID.randomUUID();
        UUID receiver = UUID.randomUUID();
        String source = openAccount(sender, "ARS");
        String destination = openAccount(receiver, "ARS");
        String marker = "private-note-" + UUID.randomUUID();
        MvcResult_ posted = new MvcResult_(postTransfer(sender, UUID.randomUUID().toString(),
                transferBody(source, destination, "\"5.00\"", marker)));
        Saga saga = new Saga(posted.id(), sender, receiver, source, destination, "c");
        awaitCommands(commands, saga, "DebitAccount.v1", 1);
        toDebited(commands, saga);
        reply(saga, "AccountCreditRejected", op(saga.id(), "credit"), destination, "ACCOUNT_NOT_FOUND");
        awaitStatus(saga.id(), "COMPENSATING");
        replyAndAwait(saga, "AccountCreditRejected", "reversal", "ACCOUNT_NOT_FOUND");
        awaitStatus(saga.id(), "REQUIRES_ATTENTION");

        assertThat(output.getAll()).doesNotContain(marker).doesNotContain(sender.toString())
                .doesNotContain(receiver.toString());
    }

    private record MvcResult_(org.springframework.test.web.servlet.MvcResult result) {
        UUID id() throws Exception {
            return UUID.fromString((String) body(result).get("id"));
        }
    }
}
