package com.homebanking.accounts.domain;

/** A debit above the balance (reason {@code INSUFFICIENT_FUNDS}). No overdraft. */
public class InsufficientFundsException extends RuntimeException {

    private final String accountNumber;

    public InsufficientFundsException(String accountNumber) {
        super("Account " + accountNumber + " does not have enough balance");
        this.accountNumber = accountNumber;
    }

    public String accountNumber() {
        return accountNumber;
    }
}
