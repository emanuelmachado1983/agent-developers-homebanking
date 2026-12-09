package com.homebanking.transfers.domain;

/** Ledger entry types the saga asks accounts-service to record (docs/EVENTS.md). */
public enum EntryType {
    TRANSFER_OUT,
    TRANSFER_IN,
    TRANSFER_REVERSAL
}
