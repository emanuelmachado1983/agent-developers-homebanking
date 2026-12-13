package com.homebanking.fixeddeposits.domain;

/** Account not in the replica or not owned by the caller (404 ACCOUNT_NOT_FOUND). */
public class AccountNotFoundException extends RuntimeException {

    public AccountNotFoundException() {
        super("AccountNotFoundException");
    }
}
