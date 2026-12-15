package com.homebanking.loans.it;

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

/** Timeouts, duplicates, late replies, DLT, races and the account replica: AC-014-09, 10, 11 and 17. */
@ExtendWith(OutputCaptureExtension.class)
class LoanReliabilityIntegrationTest extends LoansIntegrationTestSupport {

    // ------------------------------------------------------------------ AC-014-09

    // AC-014-09
    @Test
    void disbursementTimeouts_resendTheSameCommandWithBackoff_thenGiveUpWithRequiresAttentionAndErrorLog(
            CapturedOutput output) throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef loan = newLoan(commands);
        Instant created = clock.instant();

        // nothing before the deadline
        clock.set(created.plusSeconds(9));
        timeouts.resendDueCommands();
        assertThat(stepAttempts(loan.id())).isEqualTo(1);

        // attempt 2 at 10 s, next deadline +20 s; attempt 3 at 30 s, next +30 s (cap); attempt 4 at 60 s
        clock.set(created.plusSeconds(10));
        timeouts.resendDueCommands();
        assertThat(stepAttempts(loan.id())).isEqualTo(2);
        clock.set(created.plusSeconds(29));
        timeouts.resendDueCommands();
        assertThat(stepAttempts(loan.id())).isEqualTo(2);
        clock.set(created.plusSeconds(30));
        timeouts.resendDueCommands();
        assertThat(stepAttempts(loan.id())).isEqualTo(3);
        clock.set(created.plusSeconds(60));
        timeouts.resendDueCommands();
        assertThat(stepAttempts(loan.id())).isEqualTo(4);
        assertThat(status(loan.id())).isEqualTo("PENDING");

        List<ConsumerRecord<String, String>> sent = awaitCommands(commands, loan, CREDIT, 4);
        assertThat(sent).hasSize(4);
        assertThat(sent.stream().map(LoansIntegrationTestSupport::messageId).distinct()).as("new messageId each time")
                .hasSize(4);
        assertThat(sent.stream().map(ConsumerRecord::value).distinct()).as("same payload and operationId").hasSize(1);
        assertThat(sent).allSatisfy(r -> assertThat(KafkaTestConsumer.headers(r))
                .containsEntry("correlationId", loan.corr()).containsEntry("replyTo", REPLIES)
                .containsEntry("messageType", "CreditAccount.v1"));

        // attempts exhausted: gives up and sends nothing
        clock.set(created.plusSeconds(90));
        timeouts.resendDueCommands();
        assertThat(status(loan.id())).isEqualTo("REQUIRES_ATTENTION");
        assertThat(attentionReason(loan.id())).isEqualTo("DISBURSEMENT_TIMEOUT");
        assertThat(nextTimeoutAt(loan.id())).isNull();
        assertThat(settledRecords(commands, loan, CREDIT)).hasSize(4);
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(output.getAll().lines()
                .filter(l -> l.contains("ERROR") && l.contains(loan.id().toString()))
                .anyMatch(l -> l.contains("DISBURSEMENT_TIMEOUT") && l.contains(loan.corr()))).isTrue());
        assertThat(detail(loan)).doesNotContainKeys("attentionReason", "stepAttempts", "nextTimeoutAt")
                .containsEntry("status", "REQUIRES_ATTENTION");

        // a reply after giving up changes nothing and is logged at ERROR
        replyAndAwait(loan, disbursementOp(loan.id()), "AccountCredited", null);
        assertThat(status(loan.id())).isEqualTo("REQUIRES_ATTENTION");
        assertThat(detail(loan).get("disbursedAt")).isNull();
        assertThat(output.getAll().lines().filter(l -> l.contains("ERROR") && l.contains(loan.id().toString()))
                .anyMatch(l -> l.contains("AccountCredited"))).isTrue();
        // and nothing is ever collected
        clock.advance(Duration.ofDays(3650));
        collection.collectDueInstallments();
        assertThat(settledRecords(commands, loan, DEBIT)).isEmpty();
    }

    // AC-014-09
    @Test
    void installmentTimeouts_resendTheSameOperationId_thenGiveUpWithInstallmentTimeout(CapturedOutput output)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef loan = activeLoan(commands, "\"10000.00\"", 6);
        runCollectionAt(dueAt(loan, 1));
        awaitDebit(commands, loan, 1, 1);
        Instant started = clock.instant();

        clock.set(started.plusSeconds(9));
        timeouts.resendDueCommands();
        assertThat(stepAttempts(loan.id())).isEqualTo(1);
        clock.set(started.plusSeconds(10));
        timeouts.resendDueCommands();
        clock.set(started.plusSeconds(30));
        timeouts.resendDueCommands();
        clock.set(started.plusSeconds(60));
        timeouts.resendDueCommands();
        assertThat(stepAttempts(loan.id())).isEqualTo(4);
        assertThat(status(loan.id())).isEqualTo("ACTIVE");
        assertThat(installmentAttempts(loan.id(), 1)).as("a re-send is not a new attempt").isEqualTo(1);

        List<ConsumerRecord<String, String>> sent = awaitCommands(commands, loan, DEBIT, 4);
        assertThat(sent).hasSize(4);
        assertThat(sent.stream().map(LoansIntegrationTestSupport::messageId).distinct()).hasSize(4);
        assertThat(sent.stream().map(ConsumerRecord::value).distinct()).as("same operationId and payload").hasSize(1);
        assertThat(sent).allSatisfy(r -> assertThat(KafkaTestConsumer.headers(r))
                .containsEntry("correlationId", loan.corr()).containsEntry("replyTo", REPLIES));

        clock.set(started.plusSeconds(90));
        timeouts.resendDueCommands();
        assertThat(status(loan.id())).isEqualTo("REQUIRES_ATTENTION");
        assertThat(attentionReason(loan.id())).isEqualTo("INSTALLMENT_TIMEOUT");
        assertThat(settledRecords(commands, loan, DEBIT)).hasSize(4);
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(output.getAll().lines()
                .filter(l -> l.contains("ERROR") && l.contains(loan.id().toString()))
                .anyMatch(l -> l.contains("INSTALLMENT_TIMEOUT") && l.contains(loan.corr()))).isTrue());

        // a late reply changes nothing; nothing else is collected
        replyAndAwait(loan, installmentOp(loan.id(), 1, 1), "AccountDebited", null);
        assertThat(status(loan.id())).isEqualTo("REQUIRES_ATTENTION");
        assertThat(installmentStatus(loan.id(), 1)).isNotEqualTo("PAID");
        assertThat(output.getAll().lines().filter(l -> l.contains("ERROR") && l.contains(loan.id().toString()))
                .anyMatch(l -> l.contains("AccountDebited"))).isTrue();
        clock.advance(Duration.ofDays(3650));
        collection.collectDueInstallments();
        assertThat(settledRecords(commands, loan, DEBIT)).hasSize(4);
    }

    // AC-014-09: a loan that waits for time (ACTIVE, or an OVERDUE installment) never times out
    @Test
    void activeLoanWaitingForADueDateOrARetry_neverTimesOut() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef overdue = activeLoan(commands);
        clock.advance(Duration.ofHours(10)); // its due dates are later than the ones of the other loan
        LoanRef waiting = activeLoan(commands);
        runCollectionAt(dueAt(overdue, 1));
        awaitDebit(commands, overdue, 1, 1);
        replyAndAwait(overdue, installmentOp(overdue.id(), 1, 1), "AccountDebitRejected", "INSUFFICIENT_FUNDS");
        assertThat(nextTimeoutAt(waiting.id())).isNull();
        assertThat(nextTimeoutAt(overdue.id())).isNull();

        // the retry date is passed, but only the timeout job runs: nothing is re-sent, nothing changes state
        clock.advance(Duration.ofDays(3650));
        timeouts.resendDueCommands();

        assertThat(status(waiting.id())).isEqualTo("ACTIVE");
        assertThat(status(overdue.id())).isEqualTo("ACTIVE");
        assertThat(installmentStatus(overdue.id(), 1)).isEqualTo("OVERDUE");
        assertThat(settledRecords(commands, waiting, DEBIT)).isEmpty();
        assertThat(settledRecords(commands, overdue, DEBIT)).hasSize(1);
        assertThat(settledRecords(commands, waiting, CREDIT)).hasSize(1);
    }

    // AC-014-09: the timeout never touches a loan that already finished
    @Test
    void timeouts_ignoreFinalLoans() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef failed = newLoan(commands);
        replyAndAwait(failed, disbursementOp(failed.id()), "AccountCreditRejected", "ACCOUNT_NOT_FOUND");
        LoanRef paidOff = activeLoan(commands, "\"10000.00\"", 6);
        payOff(commands, paidOff);

        clock.advance(Duration.ofHours(1000));
        timeouts.resendDueCommands();

        assertThat(status(failed.id())).isEqualTo("FAILED");
        assertThat(status(paidOff.id())).isEqualTo("PAID_OFF");
        assertThat(settledRecords(commands, failed, CREDIT)).hasSize(1);
        assertThat(settledRecords(commands, paidOff, DEBIT)).hasSize(6);
    }

    // ------------------------------------------------------------------ AC-014-10

    // AC-014-10
    @Test
    void duplicateDisbursementReplies_sameMessageIdOrSameContentNewMessageId_applyOnce() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        LoanRef loan = newLoan(commands);
        String id = UUID.randomUUID().toString();

        replyWithMessageId(loan, id, disbursementOp(loan.id()), "AccountCredited", null);
        replyWithMessageId(loan, id, disbursementOp(loan.id()), "AccountCredited", null);
        String again = reply(loan, disbursementOp(loan.id()), "AccountCredited", null);
        awaitStatus(loan.id(), "ACTIVE");
        awaitProcessed(again);
        Map<String, Object> before = detail(loan);

        clock.advance(Duration.ofMinutes(5));
        replyAndAwait(loan, disbursementOp(loan.id()), "AccountCredited", null);
        replyAndAwait(loan, disbursementOp(loan.id()), "AccountCreditRejected", "ACCOUNT_NOT_FOUND");

        Map<String, Object> after = detail(loan);
        assertThat(after.get("status")).isEqualTo("ACTIVE");
        assertThat(after.get("disbursedAt")).isEqualTo(before.get("disbursedAt"));
        assertThat(after.get("failureReason")).isNull();
        assertThat(installmentsOf(after)).extracting(i -> i.get("dueAt"))
                .isEqualTo(installmentsOf(before).stream().map(i -> i.get("dueAt")).toList());
        assertThat(settledRecords(commands, loan, CREDIT)).hasSize(1);
        assertNothingInDlt(dlt, loan);
    }

    // AC-014-10
    @Test
    void duplicateInstallmentReplies_applyOnce_anotherInstallmentIsNotTouched() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        LoanRef loan = activeLoan(commands);
        runCollectionAt(dueAt(loan, 1));
        awaitDebit(commands, loan, 1, 1);
        UUID op = installmentOp(loan.id(), 1, 1);
        String id = UUID.randomUUID().toString();

        replyWithMessageId(loan, id, op, "AccountDebited", null);
        replyWithMessageId(loan, id, op, "AccountDebited", null);
        String again = reply(loan, op, "AccountDebited", null);
        awaitProcessed(again);
        awaitProcessed(id);
        Object paidAt = installment(detail(loan), 1).get("paidAt");
        clock.advance(Duration.ofMinutes(5));
        replyAndAwait(loan, op, "AccountDebited", null);
        replyAndAwait(loan, op, "AccountDebitRejected", "INSUFFICIENT_FUNDS");

        Map<String, Object> view = detail(loan);
        assertThat(installment(view, 1).get("status")).isEqualTo("PAID");
        assertThat(installment(view, 1).get("paidAt")).isEqualTo(paidAt);
        assertThat(view.get("paidInstallments")).isEqualTo(1);
        assertThat(installment(view, 2).get("status")).isEqualTo("SCHEDULED");
        assertThat(settledRecords(commands, loan, DEBIT)).hasSize(1);
        assertNothingInDlt(dlt, loan);
    }

    // AC-014-10: the duplicate reply caused by a re-send
    @Test
    void duplicateReplyCausedByAResend_changesNothingTwice() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        LoanRef loan = activeLoan(commands, "\"10000.00\"", 6);
        runCollectionAt(dueAt(loan, 1));
        awaitDebit(commands, loan, 1, 1);
        clock.advance(Duration.ofSeconds(10));
        timeouts.resendDueCommands();
        awaitCommands(commands, loan, DEBIT, 2);
        UUID op = installmentOp(loan.id(), 1, 1);

        replyAndAwait(loan, op, "AccountDebited", null);
        replyAndAwait(loan, op, "AccountDebited", null);

        assertThat(installmentStatus(loan.id(), 1)).isEqualTo("PAID");
        assertThat(detail(loan).get("paidInstallments")).isEqualTo(1);
        assertThat(settledRecords(commands, loan, DEBIT)).hasSize(2);
        assertNothingInDlt(dlt, loan);
    }

    // AC-014-10: a reply for an EARLIER attempt of an overdue installment is ignored
    @Test
    void replyForAnEarlierAttempt_isIgnored_neverDeadLettered() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        LoanRef loan = activeLoan(commands);
        runCollectionAt(dueAt(loan, 1));
        awaitDebit(commands, loan, 1, 1);
        replyAndAwait(loan, installmentOp(loan.id(), 1, 1), "AccountDebitRejected", "INSUFFICIENT_FUNDS");
        runCollectionAt(clock.instant().plus(DAY));
        awaitDebit(commands, loan, 1, 2);
        assertThat(installmentStatus(loan.id(), 1)).isEqualTo("COLLECTING");

        // replies of attempt 1 arrive again (any type) while attempt 2 is in flight
        replyAndAwait(loan, installmentOp(loan.id(), 1, 1), "AccountDebitRejected", "INSUFFICIENT_FUNDS");
        replyAndAwait(loan, installmentOp(loan.id(), 1, 1), "AccountDebited", null);
        replyAndAwait(loan, installmentOp(loan.id(), 1, 1), "AccountDebitRejected", "ACCOUNT_NOT_FOUND");

        assertThat(installmentStatus(loan.id(), 1)).as("still waiting for attempt 2").isEqualTo("COLLECTING");
        assertThat(status(loan.id())).isEqualTo("ACTIVE");
        assertThat(installmentAttempts(loan.id(), 1)).isEqualTo(2);
        assertThat(detail(loan).get("paidInstallments")).isEqualTo(0);
        assertThat(stepAttempts(loan.id())).isEqualTo(1);
        // the real reply of attempt 2 is applied
        replyAndAwait(loan, installmentOp(loan.id(), 1, 2), "AccountDebited", null);
        assertThat(installmentStatus(loan.id(), 1)).isEqualTo("PAID");
        assertNothingInDlt(dlt, loan);
    }

    // AC-014-10: late and misplaced replies are ignored, never dead-lettered
    @Test
    void lateAndMisplacedReplies_areIgnored_neverDeadLettered() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        LoanRef failed = newLoan(commands);
        replyAndAwait(failed, disbursementOp(failed.id()), "AccountCreditRejected", "ACCOUNT_NOT_FOUND");
        LoanRef pending = newLoan(commands);
        LoanRef active = activeLoan(commands);

        replyAndAwait(failed, disbursementOp(failed.id()), "AccountCredited", null);
        replyAndAwait(pending, UUID.randomUUID(), "AccountCredited", null);
        replyAndAwait(pending, installmentOp(pending.id(), 1, 1), "AccountDebited", null);
        replyAndAwait(active, installmentOp(active.id(), 1, 1), "AccountDebited", null);
        replyAndAwait(active, installmentOp(active.id(), 1, 1), "AccountDebitRejected", "INSUFFICIENT_FUNDS");
        replyAndAwait(active, UUID.randomUUID(), "AccountDebited", null);

        assertThat(status(failed.id())).isEqualTo("FAILED");
        assertThat(detail(failed).get("failureReason")).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(status(pending.id())).isEqualTo("PENDING");
        assertThat(status(active.id())).isEqualTo("ACTIVE");
        assertThat(installmentStatus(active.id(), 1)).isEqualTo("SCHEDULED");
        for (LoanRef l : List.of(failed, pending, active)) {
            assertNothingInDlt(dlt, l);
        }
    }

    // AC-014-10 / D-008-02: a reply for a loan in REQUIRES_ATTENTION changes nothing and is logged at ERROR
    @Test
    void replyForALoanInRequiresAttention_changesNothing_andIsLoggedAtError(CapturedOutput output)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef loan = activeLoan(commands, "\"10000.00\"", 6);
        runCollectionAt(dueAt(loan, 1));
        awaitDebit(commands, loan, 1, 1);
        replyAndAwait(loan, installmentOp(loan.id(), 1, 1), "AccountDebitRejected", "ACCOUNT_NOT_FOUND");
        assertThat(status(loan.id())).isEqualTo("REQUIRES_ATTENTION");

        replyAndAwait(loan, installmentOp(loan.id(), 1, 1), "AccountDebited", null);

        assertThat(status(loan.id())).isEqualTo("REQUIRES_ATTENTION");
        assertThat(installmentStatus(loan.id(), 1)).isNotEqualTo("PAID");
        assertThat(output.getAll().lines().filter(l -> l.contains("ERROR") && l.contains(loan.id().toString()))
                .anyMatch(l -> l.contains("AccountDebited"))).as("ERROR log of the reply that was not applied")
                .isTrue();
    }

    // AC-014-10
    @ParameterizedTest
    @ValueSource(strings = {"AccountCredited", "AccountCreditRejected", "AccountDebited", "AccountDebitRejected"})
    void replyWithUnknownSagaId_goesStraightToTheDlt_andConsumerKeepsWorking(String type) throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        LoanRef real = newLoan(commands);
        UUID unknown = UUID.randomUUID();
        String key = unknown.toString();
        int loans = count("loan");

        KafkaTestProducer.send(broker, REPLIES, key,
                replyJson(type, op(unknown + ":disbursement"), unknown, newAccountNumber(), "INSUFFICIENT_FUNDS"),
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), type + ".v1", "corr-ghost"));

        ConsumerRecord<String, String> dead = dlt.awaitRecord(key, TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, REPLIES, key, dead);
        assertThat(count("loan")).isEqualTo(loans);
        replyAndAwait(real, disbursementOp(real.id()), "AccountCredited", null);
        assertThat(status(real.id())).isEqualTo("ACTIVE");
    }

    // AC-014-10: poison
    @Test
    void invalidMessagesOnTheRepliesTopic_goToTheDlt() {
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        String key = UUID.randomUUID().toString();

        KafkaTestProducer.send(broker, REPLIES, key, "this is not json",
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), "AccountCredited.v1", "corr-poison"));

        assertThat(dlt.awaitRecord(key, TIMEOUT)).isNotNull();
    }

    // ------------------------------------------------------------------ AC-014-11

    // AC-014-11: the collection job twice (or more) in parallel: one command per attempt
    @Test
    void collectionJobInParallel_startsOneAttemptPerLoan() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        for (int round = 0; round < 3; round++) {
            List<LoanRef> loans = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                loans.add(activeLoan(commands, "\"10000.00\"", 6));
            }
            Instant due = dueAt(loans.getLast(), 1);
            for (LoanRef l : loans) {
                due = dueAt(l, 1).isAfter(due) ? dueAt(l, 1) : due;
            }
            clock.set(due.isAfter(clock.instant()) ? due : clock.instant());
            int threads = 4;
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch go = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            try {
                List<Future<Integer>> futures = new ArrayList<>();
                for (int i = 0; i < threads; i++) {
                    futures.add(pool.submit(() -> {
                        ready.countDown();
                        go.await();
                        return collection.collectDueInstallments();
                    }));
                }
                ready.await();
                go.countDown();
                for (Future<Integer> f : futures) {
                    f.get();
                }
            } finally {
                pool.shutdownNow();
            }

            for (LoanRef l : loans) {
                assertThat(installmentAttempts(l.id(), 1)).as("attempts of %s", l.id()).isEqualTo(1);
                assertThat(installmentStatus(l.id(), 1)).isEqualTo("COLLECTING");
                assertThat(outboxCommandsWithOperation(installmentOp(l.id(), 1, 1))).as("commands of %s", l.id())
                        .isEqualTo(1);
                assertThat(settledRecords(commands, l, DEBIT)).hasSize(1);
            }
        }
    }

    // AC-014-11: the timeout job and the disbursement reply at the same time: one consistent outcome
    @Test
    void raceBetweenTheTimeoutJobAndTheDisbursementReply_leavesOneConsistentOutcome() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        for (int round = 0; round < 3; round++) {
            LoanRef loan = newLoan(commands);
            clock.advance(Duration.ofSeconds(10));
            String replyId = raceTimeoutAndReply(() -> reply(loan, disbursementOp(loan.id()), "AccountCredited", null));
            awaitProcessed(replyId);

            assertThat(status(loan.id())).isEqualTo("ACTIVE");
            int sent = outboxCommands(loan.id(), CREDIT);
            assertThat(sent).as("the original plus at most the re-send that won the lock").isBetween(1, 2);
            clock.advance(Duration.ofHours(1000));
            timeouts.resendDueCommands();
            assertThat(outboxCommands(loan.id(), CREDIT)).isEqualTo(sent);
            assertThat(settledRecords(commands, loan, CREDIT)).hasSize(sent);
            assertThat(status(loan.id())).isEqualTo("ACTIVE");
        }
    }

    // AC-014-11: the timeout job and the installment reply at the same time
    @Test
    void raceBetweenTheTimeoutJobAndTheInstallmentReply_leavesOneConsistentOutcome() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        for (int round = 0; round < 3; round++) {
            LoanRef loan = activeLoan(commands, "\"10000.00\"", 6);
            runCollectionAt(dueAt(loan, 1));
            awaitDebit(commands, loan, 1, 1);
            clock.advance(Duration.ofSeconds(10));
            String replyId = raceTimeoutAndReply(
                    () -> reply(loan, installmentOp(loan.id(), 1, 1), "AccountDebited", null));
            awaitProcessed(replyId);

            assertThat(installmentStatus(loan.id(), 1)).isEqualTo("PAID");
            assertThat(status(loan.id())).isEqualTo("ACTIVE");
            int sent = outboxCommands(loan.id(), DEBIT);
            assertThat(sent).isBetween(1, 2);
            assertThat(installmentAttempts(loan.id(), 1)).isEqualTo(1);
            // nothing more for installment 1, even years later (installment 2 is a different attempt)
            clock.advance(Duration.ofSeconds(1));
            timeouts.resendDueCommands();
            assertThat(outboxCommandsWithOperation(installmentOp(loan.id(), 1, 1))).isEqualTo(sent);
            assertThat(outboxCommandsWithOperation(installmentOp(loan.id(), 1, 2))).isZero();
        }
    }

    private String raceTimeoutAndReply(java.util.concurrent.Callable<String> reply) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> job = pool.submit(() -> {
                go.await();
                return timeouts.resendDueCommands();
            });
            Future<String> kafkaReply = pool.submit(() -> {
                go.await();
                return reply.call();
            });
            go.countDown();
            job.get();
            return kafkaReply.get();
        } finally {
            pool.shutdownNow();
        }
    }

    // ------------------------------------------------------------------ AC-014-17

    // AC-014-17
    @Test
    void accountOpenedDeliveredTwice_leavesOneReplicaRowWithOwnerAndCurrency() {
        String number = newAccountNumber();
        UUID owner = UUID.randomUUID();
        String messageId = UUID.randomUUID().toString();

        sendAccountOpened(messageId, number, owner, "USD");
        sendAccountOpened(messageId, number, owner, "USD");
        String other = UUID.randomUUID().toString();
        sendAccountOpened(other, number, owner, "USD");
        awaitProcessed(other);

        assertThat(jdbc.queryForObject("select count(*) from account_replica where account_number = ?",
                Integer.class, number)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select currency from account_replica where account_number = ?",
                String.class, number)).isEqualTo("USD");
        assertThat(jdbc.queryForObject("select owner_id from account_replica where account_number = ?",
                UUID.class, number)).isEqualTo(owner);
    }

    // AC-014-17: other messages on accounts.events (the new loan entry types included) are ignored
    @Test
    void ledgerEntryRecorded_isIgnored_withoutDltAndWithoutPoisoningTheConsumer() {
        KafkaTestConsumer dlt = consumer(EVENTS_DLT);
        int replicas = count("account_replica");
        List<String> keys = new ArrayList<>();
        for (String type : new String[]{"LOAN_DISBURSEMENT", "LOAN_INSTALLMENT", "PAYMENT_DEBIT", "DEPOSIT"}) {
            String key = newAccountNumber();
            keys.add(key);
            String json = "{\"entryId\":\"" + UUID.randomUUID() + "\",\"accountNumber\":\"" + key
                    + "\",\"ownerId\":\"" + UUID.randomUUID() + "\",\"entryType\":\"" + type
                    + "\",\"amount\":\"10.00\",\"currency\":\"ARS\",\"balanceAfter\":\"90.00\","
                    + "\"description\":null,\"reference\":\"" + UUID.randomUUID()
                    + "\",\"recordedAt\":\"2026-12-09T10:00:00Z\"}";
            KafkaTestProducer.send(broker, ACCOUNTS_EVENTS, key, json,
                    KafkaTestProducer.envelope(UUID.randomUUID().toString(), "LedgerEntryRecorded.v1", "corr-ledger"));
        }
        // a valid AccountOpened after them is still processed
        openAccount(UUID.randomUUID(), "ARS");

        assertThat(count("account_replica")).isEqualTo(replicas + 1);
        dlt.drainToEnd();
        assertThat(dlt.records()).noneMatch(r -> keys.contains(r.key()));
    }

    // AC-014-17: an unknown currency is an invalid message
    @Test
    void accountOpenedWithUnknownCurrency_goesToTheDlt_andStoresNothing() {
        KafkaTestConsumer dlt = consumer(EVENTS_DLT);
        String number = newAccountNumber();

        sendAccountOpened(UUID.randomUUID().toString(), number, UUID.randomUUID(), "EUR");

        assertThat(dlt.awaitRecord(number, TIMEOUT)).isNotNull();
        assertThat(jdbc.queryForObject("select count(*) from account_replica where account_number = ?",
                Integer.class, number)).isZero();
    }
}
