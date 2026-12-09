package com.homebanking.accounts.application.port.in;

import com.homebanking.accounts.domain.LedgerEntry;

import java.util.List;

/** One page of ledger entries, newest first. */
public record EntriesPage(List<LedgerEntry> content, int page, int size, long totalElements, int totalPages) {

    public EntriesPage {
        content = List.copyOf(content);
    }
}
