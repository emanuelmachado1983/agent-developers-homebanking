package com.homebanking.fixeddeposits.it;

import com.homebanking.fixeddeposits.application.port.in.FixedDepositReply;
import com.homebanking.fixeddeposits.application.port.in.FixedDepositReplyUseCase;
import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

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
 * AC-010-10: the maturity job twice in parallel, or the timeout job and a reply, on the same deposit. Real threads
 * released together by a latch; no {@code @Transactional}.
 */
class FixedDepositRaceIntegrationTest extends FixedDepositsIntegrationTestSupport {

    private static final int ITERATIONS = 15;

    @Autowired
    FixedDepositReplyUseCase replies;

    private String account;
    private UUID owner;

    private UUID createPendingDeposit() throws Exception {
        if (account == null) {
            owner = UUID.randomUUID();
            account = openAccount(owner, "ARS");
        }
        var result = postDeposit(owner, UUID.randomUUID().toString(), depositBody(account, "\"5000.00\"", 30));
        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        return UUID.fromString((String) body(result).get("id"));
    }

    private static FixedDepositReply replyOf(UUID id, String step) {
        return new FixedDepositReply(UUID.randomUUID().toString(), op(id, step), id, null);
    }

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

    private UUID activeMatured() throws Exception {
        UUID id = createPendingDeposit();
        replies.onDebited(replyOf(id, "debit"));
        assertThat(status(id)).isEqualTo("ACTIVE");
        return id;
    }

    // AC-010-10
    @Test
    void maturityJobRunInParallel_sendsOnePayoutCommandPerDeposit() throws Exception {
        for (int i = 0; i < ITERATIONS; i++) {
            UUID id = activeMatured();
            clock.advance(DAY.multipliedBy(30));

            race(List.of(() -> maturity.payMaturedDeposits(), () -> maturity.payMaturedDeposits(),
                    () -> maturity.payMaturedDeposits()));

            assertThat(status(id)).as("iteration %d", i).isEqualTo("MATURING");
            assertThat(payoutCommands(id)).as("exactly one payout command, iteration %d", i).isEqualTo(1);
            assertThat(stepAttempts(id)).isEqualTo(1);
        }
    }

    // AC-010-10: AccountCredited vs the timeout job re-sending the payout
    @Test
    void creditedReplyRacingTheTimeoutJob_alwaysEndsPaidWithOneOrTwoSendsAndNoAttention() throws Exception {
        for (int i = 0; i < ITERATIONS; i++) {
            UUID id = activeMatured();
            clock.advance(DAY.multipliedBy(30));
            maturity.payMaturedDeposits();
            clock.advance(FIRST);

            race(List.of(() -> replies.onCredited(replyOf(id, "payout")), () -> timeouts.resendDueCommands()));

            assertThat(status(id)).as("iteration %d", i).isEqualTo("PAID");
            assertThat(attentionReason(id)).isNull();
            assertThat(payoutCommands(id)).isIn(1, 2);
            assertThat(nextTimeoutAt(id)).isNull();
        }
    }

    // AC-010-10: AccountDebited vs the timeout job re-sending the debit
    @Test
    void debitedReplyRacingTheTimeoutJob_alwaysEndsActiveWithoutAnyPayout() throws Exception {
        for (int i = 0; i < ITERATIONS; i++) {
            UUID id = createPendingDeposit();
            clock.advance(FIRST);

            race(List.of(() -> replies.onDebited(replyOf(id, "debit")), () -> timeouts.resendDueCommands()));

            assertThat(status(id)).as("iteration %d", i).isEqualTo("ACTIVE");
            assertThat(debitCommands(id)).isIn(1, 2);
            assertThat(payoutCommands(id)).isZero();
            assertThat(nextTimeoutAt(id)).isNull();
        }
    }

    // AC-010-10: the reply races the job that gives up: one consistent outcome, never both
    @Test
    void debitedReplyRacingTheJobThatGivesUp_endsEitherActiveOrDebitTimeout() throws Exception {
        for (int i = 0; i < ITERATIONS; i++) {
            UUID id = createPendingDeposit();
            jdbc.update("update fixed_deposit set step_attempts = 4 where id = ?", id);
            clock.advance(FIRST);

            race(List.of(() -> replies.onDebited(replyOf(id, "debit")), () -> timeouts.resendDueCommands()));

            String status = status(id);
            assertThat(status).as("iteration %d", i).isIn("ACTIVE", "REQUIRES_ATTENTION");
            if (status.equals("ACTIVE")) {
                assertThat(attentionReason(id)).isNull();
            } else {
                assertThat(attentionReason(id)).isEqualTo("DEBIT_TIMEOUT");
                assertThat(detail(new Dep(id, owner, account, "x")).get("constitutedAt")).isNull();
            }
            assertThat(payoutCommands(id)).isZero();
            assertThat(debitCommands(id)).isEqualTo(1);
        }
    }

    // AC-010-10: duplicate replies in parallel apply once
    @Test
    void duplicateDebitedRepliesInParallel_applyTheTransitionOnce() throws Exception {
        for (int i = 0; i < ITERATIONS; i++) {
            UUID id = createPendingDeposit();

            race(List.of(() -> replies.onDebited(replyOf(id, "debit")), () -> replies.onDebited(replyOf(id, "debit")),
                    () -> replies.onDebited(replyOf(id, "debit"))));

            assertThat(status(id)).isEqualTo("ACTIVE");
            assertThat(payoutCommands(id)).isZero();
        }
    }

    // AC-010-10: two timeout scans at once re-send once
    @Test
    void twoConcurrentTimeoutScans_resendEachDueCommandOnce() throws Exception {
        for (int i = 0; i < ITERATIONS; i++) {
            UUID id = createPendingDeposit();
            clock.advance(FIRST);

            race(List.of(() -> timeouts.resendDueCommands(), () -> timeouts.resendDueCommands(),
                    () -> timeouts.resendDueCommands()));

            assertThat(debitCommands(id)).as("iteration %d", i).isEqualTo(2);
            assertThat(stepAttempts(id)).isEqualTo(2);
        }
    }

    // AC-010-10: the published commands match the outbox (nothing doubled on the topic)
    @Test
    void maturityRace_publishesOnePayoutOnTheTopic() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        UUID id = activeMatured();
        clock.advance(DAY.multipliedBy(30));

        race(List.of(() -> maturity.payMaturedDeposits(), () -> maturity.payMaturedDeposits()));

        Dep dep = new Dep(id, owner, account, "x");
        assertThat(awaitCommands(commands, dep, "CreditAccount.v1", 1)).hasSize(1);
        assertThat(settledRecords(commands, dep, "CreditAccount.v1")).hasSize(1);
    }
}
