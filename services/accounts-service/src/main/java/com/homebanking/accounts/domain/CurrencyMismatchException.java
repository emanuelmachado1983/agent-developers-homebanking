package com.homebanking.accounts.domain;

/** An operation tried to mix currencies (reason {@code CURRENCY_MISMATCH}). */
public class CurrencyMismatchException extends RuntimeException {

    public CurrencyMismatchException() {
        super("Currency does not match the account currency");
    }
}
