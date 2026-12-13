package com.homebanking.transfers.it;

import com.homebanking.transfers.application.port.in.TransferReplyUseCase;
import com.homebanking.transfers.domain.AttentionReason;
import com.homebanking.transfers.domain.TransferStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AC-008-07: a reply and the timeout job on the same transfer at the same moment. Real threads released together by
 * a latch, many iterations, no {@code @Transactional}. Whatever interleaving wins, the outcome must be one of the
 * consistent ones: never a lost transition, a double transition or two commands of the next step.
 */
class TransferTimeoutRaceIntegrationTest extends SagaTimeoutIntegrationTestSupport {

    private static final int ITERATIONS = 25;

    @Autowired
    TransferReplyUseCase replies;

    private String source;
    private String destination;
    private UUID sender;

    private UUID createDueTransfer() throws Exception {
        if (source == null) {
            sender = UUID.randomUUID();
            source = openAccount(sender, "ARS");
            destination = openAccount(UUID.randomUUID(), "ARS");
        }
        MvcResult result = postTransfer(sender, UUID.randomUUID().toString(),
                transferBody(source, destination, "\"10.00\"", "race"));
        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        return UUID.fromString((String) body(result).get("id"));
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

    private void toDebited(UUID id) {
        replies.onDebited(replyOf(id, op(id, "debit"), null));
        assertThat(status(id)).isEqualTo("DEBITED");
    }

    // AC-008-07: AccountDebited vs re-send of the debit
    @Test
    void debitedReplyRacingTheTimeoutJob_alwaysEndsDebitedWithExactlyOneCredit() throws Exception {
        int replyFirstOrJobNoop = 0;
        int resentThenReplied = 0;
        for (int i = 0; i < ITERATIONS; i++) {
            UUID id = createDueTransfer();
            clock.advance(FIRST); // the deadline is exactly "now": due

            race(List.of(
                    () -> replies.onDebited(replyOf(id, op(id, "debit"), null)),
                    () -> timeoutUseCase.resendDueCommands()));

            assertThat(status(id)).as("iteration %d", i).isEqualTo("DEBITED");
            assertThat(creditCommands(id)).as("exactly one credit command, iteration %d", i).isEqualTo(1);
            assertThat(finalEvents(id)).isZero();
            assertThat(transfer(id).stepAttempts()).as("the credit step started once").isEqualTo(1);
            assertThat(transfer(id).attentionReason()).isNull();
            int debits = debitCommands(id);
            assertThat(debits).as("the debit was sent once or re-sent once").isIn(1, 2);
            if (debits == 1) {
                replyFirstOrJobNoop++;
            } else {
                resentThenReplied++;
            }
        }
        assertThat(replyFirstOrJobNoop + resentThenReplied).isEqualTo(ITERATIONS);
    }

    // AC-008-07: the reply races the job when the attempts are exhausted (the job would give up)
    @Test
    void debitedReplyRacingTheJobThatGivesUp_endsEitherDebitedOrDebitTimeout_neverBoth() throws Exception {
        for (int i = 0; i < ITERATIONS; i++) {
            UUID id = createDueTransfer();
            jdbc.update("update transfer set step_attempts = 4 where id = ?", id);
            clock.advance(FIRST);

            race(List.of(
                    () -> replies.onDebited(replyOf(id, op(id, "debit"), null)),
                    () -> timeoutUseCase.resendDueCommands()));

            TransferStatus status = transfer(id).status();
            assertThat(status).as("iteration %d", i).isIn(TransferStatus.DEBITED, TransferStatus.REQUIRES_ATTENTION);
            if (status == TransferStatus.DEBITED) {
                // the reply won: applied, the job did nothing to it
                assertThat(creditCommands(id)).isEqualTo(1);
                assertThat(transfer(id).attentionReason()).isNull();
                assertThat(transfer(id).stepAttempts()).isEqualTo(1);
            } else {
                // the job won: gave up; the late reply was not applied (state is final)
                assertThat(transfer(id).attentionReason()).isEqualTo(AttentionReason.DEBIT_TIMEOUT);
                assertThat(creditCommands(id)).isZero();
                assertThat(transfer(id).nextTimeoutAt()).isNull();
            }
            assertThat(finalEvents(id)).isZero();
            assertThat(debitCommands(id)).as("giving up or not, no extra debit").isEqualTo(1);
        }
    }

    // AC-008-07: AccountCredited vs re-send of the credit -> COMPLETED with exactly one TransferCompleted
    @Test
    void creditedReplyRacingTheTimeoutJob_alwaysCompletesWithOneEvent() throws Exception {
        for (int i = 0; i < ITERATIONS; i++) {
            UUID id = createDueTransfer();
            toDebited(id);
            clock.advance(FIRST);

            race(List.of(
                    () -> replies.onCredited(replyOf(id, op(id, "credit"), null)),
                    () -> timeoutUseCase.resendDueCommands()));

            assertThat(status(id)).as("iteration %d", i).isEqualTo("COMPLETED");
            assertThat(finalEvents(id)).as("exactly one TransferCompleted").isEqualTo(1);
            assertThat(outboxCommands("TransferCompleted.v1", id)).isEqualTo(1);
            assertThat(creditCommands(id)).as("the credit was sent once or re-sent once").isIn(1, 2);
            assertThat(reversalCommands(id)).isZero();
            assertThat(transfer(id).nextTimeoutAt()).isNull();
        }
    }

    // AC-008-07: AccountCreditRejected vs re-send of the credit -> COMPENSATING with exactly one reversal
    @Test
    void creditRejectedReplyRacingTheTimeoutJob_alwaysCompensatesWithOneReversal() throws Exception {
        for (int i = 0; i < ITERATIONS; i++) {
            UUID id = createDueTransfer();
            toDebited(id);
            clock.advance(FIRST);

            race(List.of(
                    () -> replies.onCreditRejected(replyOf(id, op(id, "credit"), "ACCOUNT_NOT_FOUND")),
                    () -> timeoutUseCase.resendDueCommands()));

            assertThat(status(id)).as("iteration %d", i).isEqualTo("COMPENSATING");
            assertThat(reversalCommands(id)).as("exactly one reversal command").isEqualTo(1);
            assertThat(creditCommands(id)).isIn(1, 2);
            assertThat(transfer(id).stepAttempts()).isEqualTo(1);
            assertThat(finalEvents(id)).isZero();
        }
    }

    // AC-008-07: two scans at the same time (two job instances / a slow scan) re-send once, not twice
    @Test
    void twoConcurrentScans_resendEachDueCommandOnce() throws Exception {
        for (int i = 0; i < ITERATIONS; i++) {
            UUID id = createDueTransfer();
            clock.advance(FIRST);

            race(List.of(
                    () -> timeoutUseCase.resendDueCommands(),
                    () -> timeoutUseCase.resendDueCommands(),
                    () -> timeoutUseCase.resendDueCommands()));

            assertThat(debitCommands(id)).as("iteration %d", i).isEqualTo(2);
            assertThat(transfer(id).stepAttempts()).isEqualTo(2);
            assertThat(transfer(id).status()).isEqualTo(TransferStatus.PENDING);
        }
    }

    // AC-008-07: the same reply twice (different messageIds) racing the job on a due transfer
    @Test
    void duplicateRepliesRacingTheJob_applyTheTransitionOnce() throws Exception {
        for (int i = 0; i < ITERATIONS; i++) {
            UUID id = createDueTransfer();
            clock.advance(Duration.ofSeconds(10));

            race(List.of(
                    () -> replies.onDebited(replyOf(id, op(id, "debit"), null)),
                    () -> replies.onDebited(replyOf(id, op(id, "debit"), null)),
                    () -> timeoutUseCase.resendDueCommands()));

            assertThat(status(id)).as("iteration %d", i).isEqualTo("DEBITED");
            assertThat(creditCommands(id)).isEqualTo(1);
        }
    }
}
