package com.homebanking.accounts.application.port.in;

import com.homebanking.accounts.domain.Account;

import java.util.List;
import java.util.UUID;

/** Read side. An account of another user is reported exactly like a missing one. */
public interface GetAccountsQuery {

    /** @return the owner's accounts ordered by {@code openedAt} */
    List<Account> listAccounts(UUID ownerId);

    /** @throws com.homebanking.accounts.domain.AccountNotFoundException if missing or not owned */
    Account getAccount(UUID ownerId, String accountNumber);

    /**
     * @param page zero-based page
     * @param size page size, already capped by the caller
     * @throws com.homebanking.accounts.domain.AccountNotFoundException if missing or not owned
     */
    EntriesPage listEntries(UUID ownerId, String accountNumber, int page, int size);
}
