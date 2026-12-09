package com.homebanking.accounts.adapter.in.web;

import com.homebanking.accounts.domain.LedgerEntry;

import java.time.Instant;
import java.util.UUID;

record EntryResponse(UUID id, String entryType, String amount, String balanceAfter, String description,
                     String reference, Instant recordedAt) {

    static EntryResponse from(LedgerEntry entry) {
        return new EntryResponse(entry.id(), entry.entryType().name(), Amounts.format(entry.amount()),
                Amounts.format(entry.balanceAfter()), entry.description(), entry.reference(), entry.recordedAt());
    }
}
