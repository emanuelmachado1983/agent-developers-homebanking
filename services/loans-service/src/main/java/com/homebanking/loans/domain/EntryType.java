package com.homebanking.loans.domain;

/** Ledger entry types the saga asks accounts-service to record (docs/EVENTS.md). */
public enum EntryType {
    LOAN_DISBURSEMENT,
    LOAN_INSTALLMENT
}
