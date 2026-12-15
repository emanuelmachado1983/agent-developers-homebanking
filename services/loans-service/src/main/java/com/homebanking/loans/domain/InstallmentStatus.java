package com.homebanking.loans.domain;

/** State of one installment (SPEC-014). */
public enum InstallmentStatus {
    SCHEDULED,
    COLLECTING,
    OVERDUE,
    PAID
}
