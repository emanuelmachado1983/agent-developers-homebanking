package com.homebanking.loans.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * One row of the schedule of a loan (SPEC-014). The amounts are frozen at creation; only the collection state changes,
 * and only through {@link Loan}.
 */
public final class Installment {

    private final int number;
    private final Money amount;
    private final Money principal;
    private final Money interest;
    private final Money balanceAfter;
    private Instant dueAt;
    private InstallmentStatus status;
    private int attempts;
    private Instant nextAttemptAt;
    private String lastFailureReason;
    private Instant paidAt;

    private Installment(int number, Money amount, Money principal, Money interest, Money balanceAfter, Instant dueAt,
                        InstallmentStatus status, int attempts, Instant nextAttemptAt, String lastFailureReason,
                        Instant paidAt) {
        this.number = number;
        this.amount = Objects.requireNonNull(amount);
        this.principal = Objects.requireNonNull(principal);
        this.interest = Objects.requireNonNull(interest);
        this.balanceAfter = Objects.requireNonNull(balanceAfter);
        this.dueAt = dueAt;
        this.status = Objects.requireNonNull(status);
        this.attempts = attempts;
        this.nextAttemptAt = nextAttemptAt;
        this.lastFailureReason = lastFailureReason;
        this.paidAt = paidAt;
    }

    /** A new installment of the schedule: {@code SCHEDULED}, no due date yet, no attempts. */
    static Installment scheduled(AmortizationSchedule.Row row) {
        return new Installment(row.number(), row.amount(), row.principal(), row.interest(), row.balanceAfter(), null,
                InstallmentStatus.SCHEDULED, 0, null, null, null);
    }

    /** Rebuilds a stored installment (persistence adapter). */
    public static Installment restore(int number, Money amount, Money principal, Money interest, Money balanceAfter,
                                      Instant dueAt, InstallmentStatus status, int attempts, Instant nextAttemptAt,
                                      String lastFailureReason, Instant paidAt) {
        return new Installment(number, amount, principal, interest, balanceAfter, dueAt, status, attempts,
                nextAttemptAt, lastFailureReason, paidAt);
    }

    /**
     * {@code true} when the installment is {@code OVERDUE}, or when it is not {@code PAID} and its due date passed
     * (it may still be {@code SCHEDULED} because an earlier one is unpaid).
     */
    public boolean isOverdueAt(Instant now) {
        if (status == InstallmentStatus.OVERDUE) {
            return true;
        }
        return status != InstallmentStatus.PAID && dueAt != null && dueAt.isBefore(now);
    }

    boolean isPaid() {
        return status == InstallmentStatus.PAID;
    }

    void setDueAt(Instant dueAt) {
        this.dueAt = dueAt;
    }

    /** SCHEDULED or OVERDUE → COLLECTING with a new attempt. */
    void startAttempt() {
        status = InstallmentStatus.COLLECTING;
        attempts++;
        nextAttemptAt = null;
    }

    void markPaid(Instant now) {
        status = InstallmentStatus.PAID;
        paidAt = now;
        nextAttemptAt = null;
        lastFailureReason = null;
    }

    void markOverdue(String reason, Instant retryAt) {
        status = InstallmentStatus.OVERDUE;
        lastFailureReason = reason;
        nextAttemptAt = retryAt;
    }

    public int number() {
        return number;
    }

    public Money amount() {
        return amount;
    }

    public Money principal() {
        return principal;
    }

    public Money interest() {
        return interest;
    }

    public Money balanceAfter() {
        return balanceAfter;
    }

    /** {@code null} until the loan is disbursed. */
    public Instant dueAt() {
        return dueAt;
    }

    public InstallmentStatus status() {
        return status;
    }

    /** Collection attempts started (0 until the first). */
    public int attempts() {
        return attempts;
    }

    /** Only in {@code OVERDUE}. */
    public Instant nextAttemptAt() {
        return nextAttemptAt;
    }

    /** Reason of the last rejected attempt; only in {@code OVERDUE}. */
    public String lastFailureReason() {
        return lastFailureReason;
    }

    public Instant paidAt() {
        return paidAt;
    }
}
