package com.homebanking.accounts.application.port.out;

import com.homebanking.accounts.domain.Account;
import com.homebanking.accounts.domain.AccountType;
import com.homebanking.accounts.domain.Currency;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LoadAccountPort {

    /** Read without lock: never use the balance of this account to change it. */
    Optional<Account> findByNumber(String accountNumber);

    /**
     * Loads the account under a pessimistic write lock held until the transaction ends. Must be the first read of the
     * account in the transaction: every balance change starts here.
     */
    Optional<Account> findByNumberForUpdate(String accountNumber);

    /** @return the owner's accounts ordered by {@code openedAt} */
    List<Account> findByOwner(UUID ownerId);

    boolean existsByOwnerTypeAndCurrency(UUID ownerId, AccountType type, Currency currency);
}
