package com.homebanking.movements.domain;

/** The account does not exist for the caller (missing or owned by someone else: same outcome). */
public class AccountNotFoundException extends RuntimeException {

    public AccountNotFoundException() {
        super("Account not found");
    }
}
