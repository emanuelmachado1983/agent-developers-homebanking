package com.homebanking.accounts.domain;

/** The owner already has an account of that (type, currency). */
public class AccountAlreadyExistsException extends RuntimeException {

    public AccountAlreadyExistsException() {
        super("An account of that type and currency already exists");
    }
}
