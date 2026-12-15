package com.homebanking.loans.adapter.out.persistence;

import com.homebanking.loans.domain.Currency;
import com.homebanking.loans.domain.Installment;
import com.homebanking.loans.domain.InstallmentStatus;
import com.homebanking.loans.domain.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

import java.math.BigDecimal;
import java.time.Instant;

/** One row of the schedule of a loan (table {@code loan_installment}, keyed by loan and installment number). */
@Embeddable
class InstallmentEmbeddable {

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "principal", nullable = false, precision = 19, scale = 2)
    private BigDecimal principal;

    @Column(name = "interest", nullable = false, precision = 19, scale = 2)
    private BigDecimal interest;

    @Column(name = "balance_after", nullable = false, precision = 19, scale = 2)
    private BigDecimal balanceAfter;

    @Column(name = "due_at")
    private Instant dueAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private InstallmentStatus status;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "last_failure_reason", length = 255)
    private String lastFailureReason;

    @Column(name = "paid_at")
    private Instant paidAt;

    protected InstallmentEmbeddable() {
    }

    static InstallmentEmbeddable from(Installment installment) {
        InstallmentEmbeddable e = new InstallmentEmbeddable();
        e.amount = installment.amount().amount();
        e.principal = installment.principal().amount();
        e.interest = installment.interest().amount();
        e.balanceAfter = installment.balanceAfter().amount();
        e.dueAt = installment.dueAt();
        e.status = installment.status();
        e.attempts = installment.attempts();
        e.nextAttemptAt = installment.nextAttemptAt();
        String reason = installment.lastFailureReason();
        e.lastFailureReason = reason != null && reason.length() > 255 ? reason.substring(0, 255) : reason;
        e.paidAt = installment.paidAt();
        return e;
    }

    Installment toDomain(int number) {
        Currency c = Currency.ARS;
        return Installment.restore(number, Money.of(amount, c), Money.of(principal, c), Money.of(interest, c),
                Money.of(balanceAfter, c), dueAt, status, attempts, nextAttemptAt, lastFailureReason, paidAt);
    }
}
