package com.homebanking.fixeddeposits.domain;

/** Ledger entry types the saga asks accounts-service to record (docs/EVENTS.md). */
public enum EntryType {
    FIXED_DEPOSIT_DEBIT,
    FIXED_DEPOSIT_PAYOUT
}
