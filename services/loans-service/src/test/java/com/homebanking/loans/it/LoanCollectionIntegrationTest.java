package com.homebanking.loans.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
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
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** The disbursement and installment-collection sagas: AC-014-04 to AC-014-08. */
@ExtendWith(OutputCaptureExtension.class)
class LoanCollectionIntegrationTest extends LoansIntegrationTestSupport {

    // AC-014-04
    @Test
    void accountCredited_activatesTheLoan_setsDisbursedAtAndEveryDueDate() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef loan = newLoan(commands);
        clock.advance(Duration.ofSeconds(3));
        Instant now = clock.instant();

        replyAndAwait(loan, disbursementOp(loan.id()), "AccountCredited", null);

        assertThat(status(loan.id())).isEqualTo("ACTIVE");
        Map<String, Object> view = detail(loan);
        assertThat(view.get("status")).isEqualTo("ACTIVE");
        assertThat(Instant.parse((String) view.get("disbursedAt"))).isEqualTo(now);
        assertThat(view.get("failureReason")).isNull();
        List<Map<String, Object>> installments = installmentsOf(view);
        assertThat(installments).hasSize(12);
        for (Map<String, Object> i : installments) {
            int k = (Integer) i.get("number");
            // day-length 1h in the test profile: a month is 30 x 1h
            assertThat(Instant.parse((String) i.get("dueAt"))).isEqualTo(now.plus(MONTH.multipliedBy(k)));
            assertThat(i.get("status")).isEqualTo("SCHEDULED");
            assertThat(i.get("overdue")).isEqualTo(false);
        }
        assertThat(nextTimeoutAt(loan.id())).as("ACTIVE waits for time, not for a reply").isNull();
        assertThat(settledRecords(commands, loan, DEBIT)).as("nothing is collected before the first due date")
                .isEmpty();
    }

    // AC-014-04
    @ParameterizedTest
    @ValueSource(strings = {"ACCOUNT_NOT_FOUND", "CURRENCY_MISMATCH", "NOT_ACCOUNT_OWNER"})
    void accountCreditRejected_failsTheLoanWithTheReason_neverCollected_neverDeadLettered(String reason)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        LoanRef loan = newLoan(commands);

        replyAndAwait(loan, disbursementOp(loan.id()), "AccountCreditRejected", reason);

        assertThat(status(loan.id())).isEqualTo("FAILED");
        Map<String, Object> view = detail(loan);
        assertThat(view.get("failureReason")).isEqualTo(reason);
        assertThat(view.get("disbursedAt")).isNull();
        assertThat(installmentsOf(view)).allSatisfy(i -> assertThat(i.get("dueAt")).isNull());
        assertThat(nextTimeoutAt(loan.id())).isNull();
        clock.advance(Duration.ofDays(3650));
        collection.collectDueInstallments();
        timeouts.resendDueCommands();
        assertThat(status(loan.id())).isEqualTo("FAILED");
        assertThat(settledRecords(commands, loan, DEBIT)).isEmpty();
        assertThat(settledRecords(commands, loan, CREDIT)).hasSize(1);
        assertNothingInDlt(dlt, loan);
    }

    // AC-014-05
    @Test
    void collection_sendsNothingBeforeDueAt_andExactlyOneDebitAtDueAt() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef loan = activeLoan(commands);
        Instant due = dueAt(loan, 1);

        runCollectionAt(due.minusMillis(1));
        assertThat(installmentStatus(loan.id(), 1)).isEqualTo("SCHEDULED");
        assertThat(settledRecords(commands, loan, DEBIT)).isEmpty();

        runCollectionAt(due);
        ConsumerRecord<String, String> command = awaitDebit(commands, loan, 1, 1);
        runCollectionAt(due);
        runCollectionAt(due.plusSeconds(5));

        assertThat(settledRecords(commands, loan, DEBIT)).hasSize(1);
        assertThat(installmentStatus(loan.id(), 1)).isEqualTo("COLLECTING");
        assertThat(installmentAttempts(loan.id(), 1)).isEqualTo(1);
        assertThat(command.key()).isEqualTo(loan.account());
        Map<String, Object> payload = json(command.value());
        assertThat(payload).containsOnlyKeys("operationId", "sagaId", "accountNumber", "requestedBy", "amount",
                "currency", "entryType", "description");
        assertThat(payload.get("operationId")).isEqualTo(installmentOp(loan.id(), 1, 1).toString());
        assertThat(payload.get("sagaId")).isEqualTo(loan.id().toString());
        assertThat(payload.get("accountNumber")).isEqualTo(loan.account());
        assertThat(payload.get("requestedBy")).isEqualTo(loan.owner().toString());
        assertThat(payload.get("amount")).isEqualTo("11549.22");
        assertThat(payload.get("currency")).isEqualTo("ARS");
        assertThat(payload.get("entryType")).isEqualTo("LOAN_INSTALLMENT");
        assertThat(payload.get("description")).isEqualTo("Loan installment 1/12");
        Map<String, String> headers = KafkaTestConsumer.headers(command);
        assertThat(headers.get("messageType")).isEqualTo("DebitAccount.v1");
        assertThat(headers.get("messageId")).isNotBlank();
        assertThat(headers.get("occurredAt")).isNotBlank();
        assertThat(headers.get("correlationId")).as("the one of the POST").isEqualTo(loan.corr());
        assertThat(headers.get("causationId")).isEqualTo(loan.id().toString());
        assertThat(headers.get("replyTo")).isEqualTo(REPLIES);
        // the saga now waits for a reply: it has a timeout again
        assertThat(stepAttempts(loan.id())).isEqualTo(1);
        assertThat(nextTimeoutAt(loan.id())).isNotNull();
    }

    // AC-014-05
    @Test
    void accountDebited_paysTheInstallment_andClearsTheTimeout() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef loan = activeLoan(commands);
        runCollectionAt(dueAt(loan, 1));
        awaitDebit(commands, loan, 1, 1);
        clock.advance(Duration.ofSeconds(2));
        Instant now = clock.instant();

        replyAndAwait(loan, installmentOp(loan.id(), 1, 1), "AccountDebited", null);

        Map<String, Object> view = detail(loan);
        assertThat(installment(view, 1).get("status")).isEqualTo("PAID");
        assertThat(Instant.parse((String) installment(view, 1).get("paidAt"))).isEqualTo(now);
        assertThat(view.get("status")).isEqualTo("ACTIVE");
        assertThat(view.get("paidInstallments")).isEqualTo(1);
        assertThat(nextTimeoutAt(loan.id())).isNull();
        // the next installment is not due yet: nothing is sent
        runCollectionAt(now.plusSeconds(1));
        assertThat(settledRecords(commands, loan, DEBIT)).hasSize(1);
    }

    // AC-014-05: every installment is collected on its date; after the last one the loan is PAID_OFF
    @Test
    void everyInstallmentIsCollectedOnItsDueDate_andTheLastOneEndsPaidOff() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef loan = activeLoan(commands, "\"10000.00\"", 6);
        for (int n = 1; n <= 6; n++) {
            payInstallment(commands, loan, n);
            assertThat(status(loan.id())).isEqualTo(n < 6 ? "ACTIVE" : "PAID_OFF");
        }

        Map<String, Object> view = detail(loan);
        assertThat(view.get("status")).isEqualTo("PAID_OFF");
        assertThat(view.get("paidOffAt")).isNotNull();
        assertThat(Instant.parse((String) view.get("paidOffAt"))).isEqualTo(clock.instant());
        assertThat(view.get("paidInstallments")).isEqualTo(6);
        List<ConsumerRecord<String, String>> debits = settledRecords(commands, loan, DEBIT);
        assertThat(debits).hasSize(6);
        List<String> amounts = debits.stream().map(r -> (String) json(r.value()).get("amount")).toList();
        assertThat(amounts).containsExactly("1970.17", "1970.17", "1970.17", "1970.17", "1970.17", "1970.20");
        Set<String> descriptions = debits.stream().map(r -> (String) json(r.value()).get("description"))
                .collect(Collectors.toSet());
        assertThat(descriptions).containsExactlyInAnyOrder("Loan installment 1/6", "Loan installment 2/6",
                "Loan installment 3/6", "Loan installment 4/6", "Loan installment 5/6", "Loan installment 6/6");
        // nothing more is ever collected
        clock.advance(Duration.ofDays(3650));
        collection.collectDueInstallments();
        timeouts.resendDueCommands();
        assertThat(settledRecords(commands, loan, DEBIT)).hasSize(6);
        assertThat(status(loan.id())).isEqualTo("PAID_OFF");
    }

    // AC-014-05 / AC-014-07: a loan that fell due while the service was paused: caught up one installment at a time
    @Test
    void catchUpAfterAPause_collectsOneInstallmentPerRun_inOrder() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef loan = activeLoan(commands, "\"10000.00\"", 6);
        runCollectionAt(dueAt(loan, 6).plusSeconds(1));

        awaitDebit(commands, loan, 1, 1);
        collection.collectDueInstallments();
        assertThat(settledRecords(commands, loan, DEBIT)).as("only the oldest unpaid").hasSize(1);

        for (int n = 1; n < 6; n++) {
            replyAndAwait(loan, installmentOp(loan.id(), n, 1), "AccountDebited", null);
            collection.collectDueInstallments();
            awaitDebit(commands, loan, n + 1, 1);
            assertThat(installmentStatus(loan.id(), n + 1)).isEqualTo("COLLECTING");
        }
        replyAndAwait(loan, installmentOp(loan.id(), 6, 1), "AccountDebited", null);
        assertThat(status(loan.id())).isEqualTo("PAID_OFF");
        assertThat(settledRecords(commands, loan, DEBIT)).hasSize(6);
    }

    // AC-014-06
    @Test
    void insufficientFunds_makesTheInstallmentOverdue_retriedAfterOneDayWithANewOperationId_untilPaid()
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        LoanRef loan = activeLoan(commands);
        Instant due = dueAt(loan, 1);
        runCollectionAt(due);
        ConsumerRecord<String, String> first = awaitDebit(commands, loan, 1, 1);
        clock.advance(Duration.ofSeconds(4));
        Instant rejectedAt = clock.instant();

        replyAndAwait(loan, installmentOp(loan.id(), 1, 1), "AccountDebitRejected", "INSUFFICIENT_FUNDS");

        assertThat(status(loan.id())).as("the loan itself stays ACTIVE").isEqualTo("ACTIVE");
        assertThat(installmentStatus(loan.id(), 1)).isEqualTo("OVERDUE");
        Map<String, Object> view = detail(loan);
        assertThat(installment(view, 1).get("overdue")).isEqualTo(true);
        assertThat(installment(view, 1).get("lastFailureReason")).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(installment(view, 1).get("attempts")).isEqualTo(1);
        assertThat(installment(view, 1).get("amount")).isEqualTo("11549.22");
        assertThat(nextTimeoutAt(loan.id())).as("an overdue installment waits for time").isNull();

        // nothing before nextAttemptAt = now + 1 day-length
        runCollectionAt(rejectedAt.plus(DAY).minusMillis(1));
        assertThat(settledRecords(commands, loan, DEBIT)).hasSize(1);
        assertThat(installmentAttempts(loan.id(), 1)).isEqualTo(1);

        // at nextAttemptAt: a new attempt with a NEW operationId, same amount
        runCollectionAt(rejectedAt.plus(DAY));
        ConsumerRecord<String, String> second = awaitDebit(commands, loan, 1, 2);
        Map<String, Object> firstPayload = json(first.value());
        Map<String, Object> secondPayload = json(second.value());
        assertThat(secondPayload.get("operationId")).isEqualTo(installmentOp(loan.id(), 1, 2).toString())
                .isNotEqualTo(firstPayload.get("operationId"));
        assertThat(secondPayload.get("amount")).isEqualTo(firstPayload.get("amount"));
        assertThat(secondPayload.get("description")).isEqualTo(firstPayload.get("description"));
        assertThat(installmentAttempts(loan.id(), 1)).isEqualTo(2);
        assertThat(installmentStatus(loan.id(), 1)).isEqualTo("COLLECTING");
        runCollectionAt(rejectedAt.plus(DAY));
        assertThat(settledRecords(commands, loan, DEBIT)).as("one command per attempt").hasSize(2);

        // rejected again: a third attempt a day later; then funds exist
        clock.advance(Duration.ofSeconds(1));
        Instant secondRejection = clock.instant();
        replyAndAwait(loan, installmentOp(loan.id(), 1, 2), "AccountDebitRejected", "INSUFFICIENT_FUNDS");
        assertThat(installmentStatus(loan.id(), 1)).isEqualTo("OVERDUE");
        runCollectionAt(secondRejection.plus(DAY));
        awaitDebit(commands, loan, 1, 3);
        replyAndAwait(loan, installmentOp(loan.id(), 1, 3), "AccountDebited", null);

        Map<String, Object> paid = detail(loan);
        assertThat(installment(paid, 1).get("status")).isEqualTo("PAID");
        assertThat(installment(paid, 1).get("amount")).as("the installment amount never changes")
                .isEqualTo("11549.22");
        assertThat(installment(paid, 1).get("overdue")).isEqualTo(false);
        assertThat(paid.get("paidInstallments")).isEqualTo(1);
        List<String> operations = settledRecords(commands, loan, DEBIT).stream()
                .map(r -> (String) json(r.value()).get("operationId")).toList();
        assertThat(operations).doesNotHaveDuplicates().hasSize(3);
        assertNothingInDlt(dlt, loan);
    }

    // AC-014-07
    @Test
    void oldestFirst_theSecondInstallmentIsNeverAttemptedUntilTheFirstIsPaid_thenCollectedOnTheNextRun()
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef loan = activeLoan(commands);
        // both installment 1 and 2 are due (and 3)
        Instant bothDue = dueAt(loan, 2);
        runCollectionAt(bothDue);
        awaitDebit(commands, loan, 1, 1);
        replyAndAwait(loan, installmentOp(loan.id(), 1, 1), "AccountDebitRejected", "INSUFFICIENT_FUNDS");
        assertThat(installmentStatus(loan.id(), 1)).isEqualTo("OVERDUE");

        // many runs at later and later dates while the first one is overdue: only installment 1 is ever attempted
        Instant retry = clock.instant().plus(DAY);
        runCollectionAt(retry);
        awaitDebit(commands, loan, 1, 2);
        collection.collectDueInstallments();
        assertThat(installmentStatus(loan.id(), 2)).isEqualTo("SCHEDULED");
        assertThat(installmentAttempts(loan.id(), 2)).isZero();
        replyAndAwait(loan, installmentOp(loan.id(), 1, 2), "AccountDebitRejected", "INSUFFICIENT_FUNDS");
        runCollectionAt(clock.instant().plus(DAY).minusSeconds(1));
        assertThat(installmentStatus(loan.id(), 2)).isEqualTo("SCHEDULED");
        assertThat(installmentAttempts(loan.id(), 2)).isZero();
        assertThat(settledRecords(commands, loan, DEBIT)).hasSize(2);

        // the first is paid on its third attempt: the second is collected on the next run
        runCollectionAt(clock.instant().plusSeconds(1));
        awaitDebit(commands, loan, 1, 3);
        replyAndAwait(loan, installmentOp(loan.id(), 1, 3), "AccountDebited", null);
        assertThat(installmentStatus(loan.id(), 2)).isEqualTo("SCHEDULED");
        collection.collectDueInstallments();
        ConsumerRecord<String, String> second = awaitDebit(commands, loan, 2, 1);
        assertThat(json(second.value()).get("description")).isEqualTo("Loan installment 2/12");
        assertThat(installmentStatus(loan.id(), 2)).isEqualTo("COLLECTING");
        assertThat(installmentAttempts(loan.id(), 3)).isZero();
    }

    // AC-014-08
    @ParameterizedTest
    @ValueSource(strings = {"ACCOUNT_NOT_FOUND", "NOT_ACCOUNT_OWNER", "CURRENCY_MISMATCH"})
    void rejectionOtherThanFunds_requiresAttention_logsError_andNothingIsCollectedAnymore(String reason,
                                                                                         CapturedOutput output)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        LoanRef loan = activeLoan(commands, "\"10000.00\"", 6);
        runCollectionAt(dueAt(loan, 1));
        awaitDebit(commands, loan, 1, 1);

        replyAndAwait(loan, installmentOp(loan.id(), 1, 1), "AccountDebitRejected", reason);

        assertThat(status(loan.id())).isEqualTo("REQUIRES_ATTENTION");
        assertThat(attentionReason(loan.id())).isEqualTo("INSTALLMENT_REJECTED");
        assertThat(nextTimeoutAt(loan.id())).isNull();
        Map<String, Object> view = detail(loan);
        assertThat(view.get("status")).isEqualTo("REQUIRES_ATTENTION");
        assertThat(view).doesNotContainKeys("attentionReason", "stepAttempts", "nextTimeoutAt");
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(output.getAll().lines()
                .filter(l -> l.contains("ERROR") && l.contains(loan.id().toString()))
                .anyMatch(l -> l.contains("INSTALLMENT_REJECTED") && l.contains(loan.corr()))).isTrue());
        // no more collection or re-send for that loan, whatever the date
        clock.advance(Duration.ofDays(3650));
        collection.collectDueInstallments();
        timeouts.resendDueCommands();
        assertThat(status(loan.id())).isEqualTo("REQUIRES_ATTENTION");
        assertThat(settledRecords(commands, loan, DEBIT)).hasSize(1);
        assertNothingInDlt(dlt, loan);
    }
}
