package com.homebanking.accounts.adapter.in.web;

import com.homebanking.accounts.domain.Account;

import java.time.Instant;

/** Account DTO; never exposes the internal id nor the owner. */
record AccountResponse(String accountNumber, String type, String currency, String balance, String status,
                       Instant openedAt) {

    static AccountResponse from(Account account) {
        return new AccountResponse(account.accountNumber(), account.type().name(), account.currency().name(),
                Amounts.format(account.balance()), account.status().name(), account.openedAt());
    }
}
