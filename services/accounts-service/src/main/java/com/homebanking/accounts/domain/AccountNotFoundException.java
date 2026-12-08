package com.homebanking.accounts.domain;

/** The account does not exist <strong>or belongs to another user</strong> (same exception, same response). */
public class AccountNotFoundException extends RuntimeException {

    public AccountNotFoundException() {
        super("Account not found");
    }
}
