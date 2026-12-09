package com.homebanking.accounts.application.port.in;

/**
 * A command reuses an {@code operationId} that was stored for the other kind of movement (a credit with the id of a
 * debit, or the other way round). Its reply cannot be resent as is: the message is invalid.
 */
public class OperationAlreadyUsedException extends RuntimeException {

    public OperationAlreadyUsedException() {
        super("operationId already used by a movement of the other direction");
    }
}
