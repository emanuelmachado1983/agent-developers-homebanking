package com.homebanking.loans.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** SPEC-014: every transition of the loan and installment state machines, at domain level. */
class LoanStateMachineTest {

    static final Instant T0 = Instant.parse("2026-12-14T10:00:00Z");
    static final DayLength DAY = new DayLength(Duration.ofHours(1));
    static final Duration MONTH = Duration.ofHours(30);
    static final TimeoutPolicy POLICY = new TimeoutPolicy(Duration.ofSeconds(10), 2, Duration.ofSeconds(30), 4);

    final UUID owner = UUID.randomUUID();

    Loan pending(int months) {
        Money principal = Money.of(new BigDecimal("100000.00"), Currency.ARS);
        AmortizationSchedule schedule = AmortizationSchedule.compute(principal, new BigDecimal("65.00"), months);
        return Loan.start(UUID.randomUUID(), owner, "0000000001", principal, months, new BigDecimal("65.00"),
                schedule, T0, POLICY, "corr-1");
    }

    Loan active(int months) {
        Loan loan = pending(months);
        loan.onCredited(Loan.disbursementOperationId(loan.id()), T0, DAY);
        return loan;
    }

    static Instant due(int number) {
        return T0.plus(MONTH.multipliedBy(number));
    }

    private static LoanAction.SendDebit collect(Loan loan, Instant now) {
        return (LoanAction.SendDebit) loan.onCollectionDue(now, POLICY).orElseThrow();
    }

    // AC-014-01
    @Test
    void start_isPendingWithFrozenScheduleAndTheDisbursementCommand() {
        Loan loan = pending(12);

        assertThat(loan.status()).isEqualTo(LoanStatus.PENDING);
        assertThat(loan.installments()).hasSize(12)
                .allSatisfy(i -> {
                    assertThat(i.status()).isEqualTo(InstallmentStatus.SCHEDULED);
                    assertThat(i.dueAt()).isNull();
                    assertThat(i.attempts()).isZero();
                });
        assertThat(loan.stepAttempts()).isEqualTo(1);
        assertThat(loan.nextTimeoutAt()).isEqualTo(T0.plusSeconds(10));
        LoanAction.SendCredit credit = loan.disbursementCommand();
        assertThat(credit.operationId())
                .isEqualTo(UUID.nameUUIDFromBytes((loan.id() + ":disbursement").getBytes()));
        assertThat(credit.sagaId()).isEqualTo(loan.id());
        assertThat(credit.amount().amount()).isEqualByComparingTo("100000.00");
        assertThat(credit.entryType()).isEqualTo(EntryType.LOAN_DISBURSEMENT);
        assertThat(credit.description()).isEqualTo("Loan disbursement");
    }

    // AC-014-04
    @Test
    void credited_activatesTheLoanAndSetsEveryDueDate() {
        Loan loan = pending(6);

        loan.onCredited(Loan.disbursementOperationId(loan.id()), T0.plusSeconds(3), DAY);

        assertThat(loan.status()).isEqualTo(LoanStatus.ACTIVE);
        assertThat(loan.disbursedAt()).isEqualTo(T0.plusSeconds(3));
        for (Installment i : loan.installments()) {
            assertThat(i.dueAt()).isEqualTo(T0.plusSeconds(3).plus(MONTH.multipliedBy(i.number())));
        }
        assertThat(loan.nextTimeoutAt()).as("ACTIVE waits for time, not for a reply").isNull();
    }

    // AC-014-04
    @Test
    void creditRejected_failsTheLoanWithTheReason_andNothingIsEverCollected() {
        Loan loan = pending(6);

        loan.onCreditRejected(Loan.disbursementOperationId(loan.id()), "ACCOUNT_NOT_FOUND", T0);

        assertThat(loan.status()).isEqualTo(LoanStatus.FAILED);
        assertThat(loan.failureReason()).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(loan.disbursedAt()).isNull();
        assertThat(loan.onCollectionDue(T0.plus(Duration.ofDays(3650)), POLICY)).isEmpty();
        assertThat(loan.onTimeout(T0.plus(Duration.ofDays(3650)), POLICY)).isEmpty();
        assertThatThrownBy(() -> loan.onCredited(Loan.disbursementOperationId(loan.id()), T0, DAY))
                .isInstanceOf(InvalidTransitionException.class);
    }

    // AC-014-10
    @Test
    void disbursementReplyWithAnotherOperationId_isInvalidAndChangesNothing() {
        Loan loan = pending(6);

        assertThatThrownBy(() -> loan.onCredited(UUID.randomUUID(), T0, DAY))
                .isInstanceOf(InvalidTransitionException.class);
        assertThatThrownBy(() -> loan.onCreditRejected(UUID.randomUUID(), "X", T0))
                .isInstanceOf(InvalidTransitionException.class);

        assertThat(loan.status()).isEqualTo(LoanStatus.PENDING);
    }

    // AC-014-10
    @Test
    void creditedTwice_secondIsInvalid() {
        Loan loan = active(6);

        assertThatThrownBy(() -> loan.onCredited(Loan.disbursementOperationId(loan.id()), T0.plusSeconds(5), DAY))
                .isInstanceOf(InvalidTransitionException.class);
        assertThat(loan.disbursedAt()).isEqualTo(T0);
    }

    // AC-014-05
    @Test
    void collection_nothingBeforeDueAt_thenExactlyOneDebitWithTheInstallmentData() {
        Loan loan = active(6);

        assertThat(loan.onCollectionDue(due(1).minusMillis(1), POLICY)).isEmpty();
        LoanAction.SendDebit debit = collect(loan, due(1));

        assertThat(debit.operationId()).isEqualTo(Loan.installmentOperationId(loan.id(), 1, 1))
                .isEqualTo(UUID.nameUUIDFromBytes((loan.id() + ":installment:1:attempt:1").getBytes()));
        assertThat(debit.sagaId()).isEqualTo(loan.id());
        assertThat(debit.requestedBy()).isEqualTo(owner);
        assertThat(debit.accountNumber()).isEqualTo("0000000001");
        assertThat(debit.amount()).isEqualTo(loan.installments().getFirst().amount());
        assertThat(debit.entryType()).isEqualTo(EntryType.LOAN_INSTALLMENT);
        assertThat(debit.description()).isEqualTo("Loan installment 1/6");
        Installment first = loan.installments().getFirst();
        assertThat(first.status()).isEqualTo(InstallmentStatus.COLLECTING);
        assertThat(first.attempts()).isEqualTo(1);
        assertThat(loan.stepAttempts()).isEqualTo(1);
        assertThat(loan.nextTimeoutAt()).isEqualTo(due(1).plusSeconds(10));
        // a second run changes nothing: one command per attempt
        assertThat(loan.onCollectionDue(due(1).plusSeconds(1), POLICY)).isEmpty();
    }

    // AC-014-05
    @Test
    void debited_paysTheInstallment_andTheLastOneEndsPaidOff() {
        Loan loan = active(6);
        for (int n = 1; n <= 6; n++) {
            collect(loan, due(n));
            assertThat(loan.status()).isEqualTo(LoanStatus.ACTIVE);

            loan.onDebited(Loan.installmentOperationId(loan.id(), n, 1), due(n).plusSeconds(1));

            assertThat(loan.installments().get(n - 1).status()).isEqualTo(InstallmentStatus.PAID);
            assertThat(loan.installments().get(n - 1).paidAt()).isEqualTo(due(n).plusSeconds(1));
            assertThat(loan.paidInstallments()).isEqualTo(n);
        }

        assertThat(loan.status()).isEqualTo(LoanStatus.PAID_OFF);
        assertThat(loan.paidOffAt()).isEqualTo(due(6).plusSeconds(1));
        assertThat(loan.outstandingPrincipal().amount()).isEqualByComparingTo("0.00");
        assertThat(loan.nextInstallment()).isEmpty();
        assertThat(loan.onCollectionDue(due(7), POLICY)).isEmpty();
        assertThatThrownBy(() -> loan.onDebited(Loan.installmentOperationId(loan.id(), 6, 1), due(7)))
                .isInstanceOf(InvalidTransitionException.class);
    }

    // AC-014-06
    @Test
    void rejectedForFunds_makesTheInstallmentOverdue_retriedAfterADayWithANewOperationId() {
        Loan loan = active(6);
        LoanAction.SendDebit first = collect(loan, due(1));
        Instant rejectedAt = due(1).plusSeconds(2);

        var result = loan.onDebitRejected(first.operationId(), "INSUFFICIENT_FUNDS", rejectedAt, DAY);

        assertThat(result).isEmpty();
        Installment one = loan.installments().getFirst();
        assertThat(one.status()).isEqualTo(InstallmentStatus.OVERDUE);
        assertThat(one.nextAttemptAt()).isEqualTo(rejectedAt.plus(DAY.value()));
        assertThat(one.lastFailureReason()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(loan.status()).isEqualTo(LoanStatus.ACTIVE);
        assertThat(loan.nextTimeoutAt()).isNull();
        assertThat(loan.onCollectionDue(rejectedAt.plus(DAY.value()).minusMillis(1), POLICY)).isEmpty();

        LoanAction.SendDebit second = collect(loan, rejectedAt.plus(DAY.value()));

        assertThat(second.operationId()).isNotEqualTo(first.operationId())
                .isEqualTo(Loan.installmentOperationId(loan.id(), 1, 2));
        assertThat(second.amount()).as("no late fees").isEqualTo(first.amount());
        assertThat(one.attempts()).isEqualTo(2);
        // the rejection of the FIRST attempt arriving again is a reply of an earlier attempt: ignored
        assertThatThrownBy(() -> loan.onDebitRejected(first.operationId(), "INSUFFICIENT_FUNDS", rejectedAt, DAY))
                .isInstanceOf(InvalidTransitionException.class);
        assertThatThrownBy(() -> loan.onDebited(first.operationId(), rejectedAt))
                .isInstanceOf(InvalidTransitionException.class);
        loan.onDebited(second.operationId(), rejectedAt.plus(DAY.value()).plusSeconds(1));
        assertThat(one.status()).isEqualTo(InstallmentStatus.PAID);
    }

    // AC-014-07
    @Test
    void oldestFirst_laterInstallmentIsNeverAttemptedWhileAnEarlierOneIsUnpaid() {
        Loan loan = active(6);
        LoanAction.SendDebit first = collect(loan, due(1));
        loan.onDebitRejected(first.operationId(), "INSUFFICIENT_FUNDS", due(1), DAY);
        Instant wayLater = due(3);

        // the first is overdue and ready: it is the one attempted, not the second or third, though they are due too
        LoanAction.SendDebit retry = (LoanAction.SendDebit) loan.onCollectionDue(wayLater, POLICY).orElseThrow();
        assertThat(retry.operationId()).isEqualTo(Loan.installmentOperationId(loan.id(), 1, 2));
        assertThat(loan.installments().get(1).status()).isEqualTo(InstallmentStatus.SCHEDULED);
        assertThat(loan.installments().get(1).attempts()).isZero();
        loan.onDebitRejected(retry.operationId(), "INSUFFICIENT_FUNDS", wayLater, DAY);
        // not yet ready again: nothing at all is attempted
        assertThat(loan.onCollectionDue(wayLater.plusSeconds(1), POLICY)).isEmpty();
        assertThat(loan.installments().get(1).attempts()).isZero();

        Instant ready = wayLater.plus(DAY.value());
        LoanAction.SendDebit again = collect(loan, ready);
        loan.onDebited(again.operationId(), ready);
        // now the second is collected on the next run
        LoanAction.SendDebit second = collect(loan, ready.plusSeconds(1));
        assertThat(second.operationId()).isEqualTo(Loan.installmentOperationId(loan.id(), 2, 1));
        assertThat(loan.installments().get(1).status()).isEqualTo(InstallmentStatus.COLLECTING);
    }

    // AC-014-08
    @Test
    void rejectionOtherThanFunds_requiresAttention_andNothingMoreIsCollectedOrResent() {
        for (String reason : new String[]{"ACCOUNT_NOT_FOUND", "NOT_ACCOUNT_OWNER", "CURRENCY_MISMATCH"}) {
            Loan loan = active(6);
            LoanAction.SendDebit debit = collect(loan, due(1));

            var action = loan.onDebitRejected(debit.operationId(), reason, due(1).plusSeconds(1), DAY);

            assertThat(action).containsInstanceOf(LoanAction.RequireAttention.class);
            assertThat(loan.status()).isEqualTo(LoanStatus.REQUIRES_ATTENTION);
            assertThat(loan.attentionReason()).isEqualTo(AttentionReason.INSTALLMENT_REJECTED);
            assertThat(loan.onCollectionDue(due(6), POLICY)).isEmpty();
            assertThat(loan.onTimeout(due(6), POLICY)).isEmpty();
            assertThatThrownBy(() -> loan.onDebited(debit.operationId(), due(6)))
                    .isInstanceOf(InvalidTransitionException.class);
        }
    }

    // AC-014-09
    @Test
    void disbursementTimeouts_resendTheSameCommandWithBackoff_thenGiveUp() {
        Loan loan = pending(6);
        UUID op = Loan.disbursementOperationId(loan.id());

        assertThat(loan.onTimeout(T0.plusSeconds(9), POLICY)).isEmpty();
        var second = (LoanAction.SendCredit) loan.onTimeout(T0.plusSeconds(10), POLICY).orElseThrow();
        assertThat(second.operationId()).isEqualTo(op);
        assertThat(loan.stepAttempts()).isEqualTo(2);
        assertThat(loan.nextTimeoutAt()).isEqualTo(T0.plusSeconds(10 + 20));
        var third = (LoanAction.SendCredit) loan.onTimeout(T0.plusSeconds(30), POLICY).orElseThrow();
        assertThat(third.operationId()).isEqualTo(op);
        assertThat(loan.nextTimeoutAt()).isEqualTo(T0.plusSeconds(30 + 30));
        loan.onTimeout(T0.plusSeconds(60), POLICY).orElseThrow();
        assertThat(loan.stepAttempts()).isEqualTo(4);

        var gaveUp = loan.onTimeout(T0.plusSeconds(90), POLICY).orElseThrow();

        assertThat(gaveUp).isInstanceOf(LoanAction.GaveUp.class);
        assertThat(loan.status()).isEqualTo(LoanStatus.REQUIRES_ATTENTION);
        assertThat(loan.attentionReason()).isEqualTo(AttentionReason.DISBURSEMENT_TIMEOUT);
        assertThat(loan.nextTimeoutAt()).isNull();
        assertThat(loan.onTimeout(T0.plusSeconds(500), POLICY)).isEmpty();
    }

    // AC-014-09
    @Test
    void installmentTimeouts_resendTheSameOperationId_thenGiveUpWithInstallmentTimeout() {
        Loan loan = active(6);
        LoanAction.SendDebit debit = collect(loan, due(1));
        Instant t = due(1);

        for (int expectedAttempt = 2; expectedAttempt <= 4; expectedAttempt++) {
            t = loan.nextTimeoutAt();
            var resend = (LoanAction.SendDebit) loan.onTimeout(t, POLICY).orElseThrow();
            assertThat(resend.operationId()).as("same operationId").isEqualTo(debit.operationId());
            assertThat(resend.amount()).isEqualTo(debit.amount());
            assertThat(loan.stepAttempts()).isEqualTo(expectedAttempt);
        }
        assertThat(loan.installments().getFirst().attempts()).as("a re-send is not a new attempt").isEqualTo(1);

        var gaveUp = loan.onTimeout(loan.nextTimeoutAt(), POLICY).orElseThrow();

        assertThat(gaveUp).isInstanceOf(LoanAction.GaveUp.class);
        assertThat(loan.status()).isEqualTo(LoanStatus.REQUIRES_ATTENTION);
        assertThat(loan.attentionReason()).isEqualTo(AttentionReason.INSTALLMENT_TIMEOUT);
        assertThat(loan.onCollectionDue(due(6), POLICY)).isEmpty();
    }

    // AC-014-09
    @Test
    void activeLoanWaitingForADueDate_neverTimesOut() {
        Loan loan = active(6);

        assertThat(loan.nextTimeoutAt()).isNull();
        assertThat(loan.onTimeout(due(6).plus(Duration.ofDays(365)), POLICY)).isEmpty();
        assertThat(loan.status()).isEqualTo(LoanStatus.ACTIVE);
        // and an overdue installment waiting for its retry neither
        LoanAction.SendDebit debit = collect(loan, due(1));
        loan.onDebitRejected(debit.operationId(), "INSUFFICIENT_FUNDS", due(1), DAY);
        assertThat(loan.nextTimeoutAt()).isNull();
        assertThat(loan.onTimeout(due(6), POLICY)).isEmpty();
    }

    // AC-014-10
    @Test
    void repliesWithoutAnOpenStep_areInvalid() {
        Loan loan = active(6);

        assertThatThrownBy(() -> loan.onDebited(Loan.installmentOperationId(loan.id(), 1, 1), due(1)))
                .as("nothing is collecting").isInstanceOf(InvalidTransitionException.class);
        assertThatThrownBy(() -> loan.onDebitRejected(UUID.randomUUID(), "INSUFFICIENT_FUNDS", due(1), DAY))
                .isInstanceOf(InvalidTransitionException.class);
    }

    // AC-014-13
    @Test
    void derivedValues_followThePaidInstallments() {
        Loan loan = active(6);
        assertThat(loan.paidInstallments()).isZero();
        assertThat(loan.outstandingPrincipal().amount()).isEqualByComparingTo("100000.00");
        assertThat(loan.nextInstallment().orElseThrow().number()).isEqualTo(1);

        LoanAction.SendDebit debit = collect(loan, due(1));
        loan.onDebited(debit.operationId(), due(1));

        assertThat(loan.paidInstallments()).isEqualTo(1);
        assertThat(loan.outstandingPrincipal()).isEqualTo(loan.installments().getFirst().balanceAfter());
        assertThat(loan.nextInstallment().orElseThrow().number()).isEqualTo(2);
    }
}
