package com.homebanking.movements.domain;

/** Data of a consumed event that breaks a domain rule. The message never contains the offending value. */
public class InvalidMovementDataException extends RuntimeException {

    public InvalidMovementDataException(String message) {
        super(message);
    }
}
