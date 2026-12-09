package com.homebanking.accounts.application.port.out;

import com.homebanking.accounts.domain.Account;

public interface SaveAccountPort {

    /**
     * @return the saved account
     * @throws com.homebanking.accounts.domain.AccountAlreadyExistsException if the owner already has an account of
     *                                                                       that (type, currency)
     * @throws AccountNumberTakenException                                   if another account already has that
     *                                                                       accountNumber (retry with a new number)
     */
    Account create(Account account);

    /** Saves the new balance of an account loaded with {@link LoadAccountPort#findByNumberForUpdate}. */
    void updateBalance(Account account);
}
