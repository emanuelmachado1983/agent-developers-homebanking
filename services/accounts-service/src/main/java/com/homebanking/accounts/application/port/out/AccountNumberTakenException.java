package com.homebanking.accounts.application.port.out;

/**
 * {@link SaveAccountPort#create} lost a race for the generated account number (another account was stored with it
 * after {@link AccountNumberGenerator#nextAccountNumber()} checked it). The opening can be retried, in a new
 * transaction, with a new number.
 */
public class AccountNumberTakenException extends RuntimeException {

    public AccountNumberTakenException() {
        super("The generated account number is already taken");
    }
}
