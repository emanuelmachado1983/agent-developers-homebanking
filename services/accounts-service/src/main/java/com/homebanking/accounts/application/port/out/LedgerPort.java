package com.homebanking.accounts.application.port.out;

import com.homebanking.accounts.domain.LedgerEntry;

import java.util.List;

public interface LedgerPort {

    void record(LedgerEntry entry);

    /** @return one page of the account's entries, newest first */
    List<LedgerEntry> findNewestFirst(String accountNumber, int page, int size);

    long count(String accountNumber);
}
