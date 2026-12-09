package com.homebanking.accounts.application.port.in;

import com.homebanking.accounts.domain.Account;
import com.homebanking.accounts.domain.AccountType;
import com.homebanking.accounts.domain.Currency;

import java.util.UUID;

/** Opens an account for a user (REST). Publishes {@code AccountOpened.v1}. */
public interface OpenAccountUseCase {

    /** @throws com.homebanking.accounts.domain.AccountAlreadyExistsException if the user has that (type, currency) */
    Account open(UUID ownerId, AccountType type, Currency currency);
}
