package com.homebanking.transfers.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.transfers.application.port.in.TransferReply;
import com.homebanking.transfers.application.port.in.TransferReplyUseCase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Round 2 (SPEC-004): the pessimistic lock on the transfer under concurrent replies (different messageIds, so the
 * idempotency guard does not hide a race), long failure reasons, the after-commit REQUIRES_ATTENTION log and the
 * combined 400 field errors. Not {@code @Transactional}.
 *
 * Without the write lock on the transfer, two threads would both read the same state and both apply the transition,
 * producing two CreditAccount rows (a) or both a TransferCompleted and a reversal (b).
 */
@ExtendWith(OutputCaptureExtension.class)
class TransferSagaConcurrencyIntegrationTest extends TransfersIntegrationTestSupport {

    private static final int ITERATIONS = 20;

    @Autowired
    TransferReplyUseCase useCase;

    private String source;
    private String destination;
    private UUID sender;

    private void accounts() {
        if (source == null) {
            sender = UUID.randomUUID();
            source = openAccount(sender, "ARS");
            destination = openAccount(UUID.randomUUID(), "ARS");
        }
    }

    private UUID createTransfer() throws Exception {
        accounts();
        MvcResult result = postTransfer(sender, UUID.randomUUID().toString(),
                transferBody(source, destination, "\"10.00\"", "race"));
        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        return UUID.fromString((String) body(result).get("id"));
    }

    private static TransferReply reply(UUID sagaId, UUID operationId, String reason) {
        return new TransferReply(UUID.randomUUID().toString(), operationId, sagaId, reason);
    }

    /** Runs all actions released together by a latch; fails the test if any throws. */
    private static void race(List<Runnable> actions) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(actions.size());
        try {
            CountDownLatch ready = new CountDownLatch(actions.size());
            CountDownLatch go = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();
            for (Runnable action : actions) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    action.run();
                    return null;
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            for (Future<?> f : futures) {
                f.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private int outboxRows(UUID sagaId, String messageType) {
        return jdbc.queryForObject("select count(*) from outbox_message where message_type = ? and payload like ?",
                Integer.class, messageType, "%" + sagaId + "%");
    }

    private int creditRows(UUID sagaId, UUID operationId) {
        return jdbc.queryForObject("select count(*) from outbox_message where message_type = 'CreditAccount.v1' "
                + "and payload like ?", Integer.class, "%" + operationId + "%");
    }

    private void toDebited(UUID id) {
        useCase.onDebited(reply(id, op(id, "debit"), null));
        assertThat(status(id)).isEqualTo("DEBITED");
    }

    private void toCompensating(UUID id) {
        toDebited(id);
        useCase.onCreditRejected(reply(id, op(id, "credit"), "ACCOUNT_NOT_FOUND"));
        assertThat(status(id)).isEqualTo("COMPENSATING");
    }

    // AC-004-03, AC-004-08: two copies of AccountDebited (different messageIds) -> exactly one CreditAccount
    @Test
    void concurrentDuplicateDebitedReplies_sendExactlyOneCredit() throws Exception {
        for (int i = 0; i < ITERATIONS; i++) {
            UUID id = createTransfer();

            race(List.of(
                    () -> useCase.onDebited(reply(id, op(id, "debit"), null)),
                    () -> useCase.onDebited(reply(id, op(id, "debit"), null))));

            assertThat(status(id)).as("iteration %d", i).isEqualTo("DEBITED");
            assertThat(creditRows(id, op(id, "credit"))).as("iteration %d", i).isEqualTo(1);
            assertThat(outboxRows(id, "TransferCompleted.v1") + outboxRows(id, "TransferFailed.v1")).isZero();
        }
    }

    // AC-004-03, AC-004-08: the produced message really is one on the topic
    @Test
    void concurrentDuplicateDebitedReplies_publishExactlyOneCreditAccountMessage() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);

        race(List.of(
                () -> useCase.onDebited(reply(saga.id(), op(saga.id(), "debit"), null)),
                () -> useCase.onDebited(reply(saga.id(), op(saga.id(), "debit"), null)),
                () -> useCase.onDebited(reply(saga.id(), op(saga.id(), "debit"), null))));

        awaitCommands(commands, saga, "CreditAccount.v1", 1);
        assertThat(settledRecords(commands, saga, "CreditAccount.v1")).hasSize(1);
        assertThat(status(saga.id())).isEqualTo("DEBITED");
    }

    // AC-004-04, AC-004-05, AC-004-06: credited vs credit-rejected: exactly one outcome, never both
    @Test
    void concurrentCreditedAndCreditRejected_produceExactlyOneOutcome() throws Exception {
        int completed = 0;
        int compensating = 0;
        for (int i = 0; i < ITERATIONS; i++) {
            UUID id = createTransfer();
            toDebited(id);

            race(List.of(
                    () -> useCase.onCredited(reply(id, op(id, "credit"), null)),
                    () -> useCase.onCreditRejected(reply(id, op(id, "credit"), "ACCOUNT_NOT_FOUND"))));

            String status = status(id);
            int completedMsgs = outboxRows(id, "TransferCompleted.v1");
            int reversals = creditRows(id, op(id, "reversal"));
            assertThat(outboxRows(id, "TransferFailed.v1")).as("no final failure yet, iteration %d", i).isZero();
            if (status.equals("COMPLETED")) {
                completed++;
                assertThat(completedMsgs).as("iteration %d", i).isEqualTo(1);
                assertThat(reversals).as("iteration %d", i).isZero();
            } else {
                compensating++;
                assertThat(status).as("iteration %d", i).isEqualTo("COMPENSATING");
                assertThat(completedMsgs).as("iteration %d", i).isZero();
                assertThat(reversals).as("iteration %d", i).isEqualTo(1);
            }
        }
        assertThat(completed + compensating).isEqualTo(ITERATIONS);
    }

    // AC-004-06, AC-004-08: two copies of the reversal credited reply -> one FAILED, one TransferFailed
    @Test
    void concurrentDuplicateReversalCreditedReplies_failOnceWithOneTransferFailed() throws Exception {
        for (int i = 0; i < ITERATIONS; i++) {
            UUID id = createTransfer();
            toCompensating(id);

            race(List.of(
                    () -> useCase.onCredited(reply(id, op(id, "reversal"), null)),
                    () -> useCase.onCredited(reply(id, op(id, "reversal"), null))));

            assertThat(status(id)).as("iteration %d", i).isEqualTo("FAILED");
            assertThat(compensated(id)).isTrue();
            assertThat(outboxRows(id, "TransferFailed.v1")).as("iteration %d", i).isEqualTo(1);
            assertThat(outboxRows(id, "TransferCompleted.v1")).isZero();
        }
    }

    // AC-004-07: reversal credited vs reversal rejected -> exactly one outcome
    @Test
    void concurrentReversalCreditedAndRejected_produceExactlyOneOutcome() throws Exception {
        for (int i = 0; i < ITERATIONS; i++) {
            UUID id = createTransfer();
            toCompensating(id);

            race(List.of(
                    () -> useCase.onCredited(reply(id, op(id, "reversal"), null)),
                    () -> useCase.onCreditRejected(reply(id, op(id, "reversal"), "ACCOUNT_NOT_FOUND"))));

            String status = status(id);
            assertThat(status).as("iteration %d", i).isIn("FAILED", "REQUIRES_ATTENTION");
            if (status.equals("FAILED")) {
                assertThat(compensated(id)).isTrue();
                assertThat(outboxRows(id, "TransferFailed.v1")).isEqualTo(1);
            } else {
                assertThat(outboxRows(id, "TransferFailed.v1")).isZero();
            }
        }
    }

    // AC-004-05: a reason longer than 255 characters must not break the compensation
    @Test
    void creditRejectedWithVeryLongReason_stillCompensatesAndBoundsStoredReason() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        toDebited(commands, saga);
        String longReason = "R".repeat(600);

        String messageId = reply(saga, "AccountCreditRejected", op(saga.id(), "credit"), saga.destination(),
                longReason);

        awaitStatus(saga.id(), "COMPENSATING");
        awaitProcessed(messageId);
        awaitCommands(commands, saga, "CreditAccount.v1", 2);
        assertThat(settledRecords(commands, saga, "CreditAccount.v1")).hasSize(2);
        String stored = failureReason(saga.id());
        assertThat(stored).isNotNull();
        assertThat(stored.length()).isLessThanOrEqualTo(255);
        assertThat(stored).startsWith("RRRR");
        assertThat(jdbc.queryForObject("select count(*) from processed_message where message_id = ?",
                Integer.class, messageId)).isEqualTo(1);
        // the saga still finishes: reversal credited -> FAILED compensated
        replyAndAwait(saga, "AccountCredited", "reversal", null);
        awaitStatus(saga.id(), "FAILED");
        assertThat(compensated(saga.id())).isTrue();
    }

    // AC-004-07: the ERROR log is written (after commit) and still carries transferId and correlationId
    @Test
    void requiresAttention_logsErrorWithTransferIdAndCorrelationIdAfterCommit(CapturedOutput output)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        toCompensating(commands, saga);

        reply(saga, "AccountCreditRejected", op(saga.id(), "reversal"), saga.source(), "ACCOUNT_NOT_FOUND");

        await().atMost(TIMEOUT).untilAsserted(() ->
                assertThat(output.getAll().lines()
                        .filter(l -> l.contains("ERROR") && l.contains("REQUIRES_ATTENTION"))
                        .anyMatch(l -> l.contains(saga.id().toString()) && l.contains(saga.corr())))
                        .as("ERROR line with transferId and correlationId").isTrue());
        // once the alert is visible the state is durable
        assertThat(status(saga.id())).isEqualTo("REQUIRES_ATTENTION");
    }

    // AC-004-07: a transaction that rolls back does not alert (nothing logged for a transfer that never got there)
    @Test
    void requiresAttention_notLoggedForTransfersThatAreNotInThatState(CapturedOutput output) throws Exception {
        UUID id = createTransfer();
        toCompensating(id);
        useCase.onCredited(reply(id, op(id, "reversal"), null));

        assertThat(output.getAll().lines()
                .filter(l -> l.contains("ERROR") && l.contains(id.toString()))).isEmpty();
    }

    // AC-004-02: invalid amount AND another invalid field -> one 400 listing both
    @Test
    void createTransfer_invalidAmountAndInvalidOtherField_returnsOne400ListingBothFields() throws Exception {
        UUID user = UUID.randomUUID();
        int transfers = count("transfer");
        awaitOutboxDrained();
        int outbox = count("outbox_message");
        String body = "{\"sourceAccountNumber\":\"\",\"destinationAccountNumber\":\"2\",\"amount\":\"abc\","
                + "\"description\":\"" + "d".repeat(141) + "\"}";

        MvcResult result = postTransfer(user, null, body);

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        Map<String, Object> problem = body(result);
        assertThat(problem.get("errorCode")).isEqualTo("VALIDATION_ERROR");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> errors = (List<Map<String, Object>>) problem.get("errors");
        assertThat(errors).extracting(e -> e.get("field"))
                .contains("amount", "sourceAccountNumber", "description");
        assertThat(result.getResponse().getContentAsString()).doesNotContain("abc");
        assertThat(count("transfer")).isEqualTo(transfers);
        assertThat(count("outbox_message")).isEqualTo(outbox);
    }

}
