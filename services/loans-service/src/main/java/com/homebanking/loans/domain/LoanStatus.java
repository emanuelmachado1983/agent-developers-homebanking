package com.homebanking.loans.domain;

/** State of a loan (docs/EVENTS.md, "Loan sagas"). */
public enum LoanStatus {
    PENDING,
    ACTIVE,
    PAID_OFF,
    FAILED,
    REQUIRES_ATTENTION;

    public boolean isFinal() {
        return this == PAID_OFF || this == FAILED || this == REQUIRES_ATTENTION;
    }

    /**
     * The loan counts as "active" for the one-loan-per-user rule (D-014-04): {@code PENDING}, {@code ACTIVE} and
     * {@code REQUIRES_ATTENTION}.
     */
    public boolean blocksNewLoans() {
        return this == PENDING || this == ACTIVE || this == REQUIRES_ATTENTION;
    }
}
