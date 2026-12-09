package com.homebanking.transfers.domain;

/**
 * A reply that does not fit the transfer's current state or step (duplicate, late or out of order). The domain rejects
 * it and leaves the transfer untouched; the caller decides what to do (the saga ignores it and logs at INFO).
 */
public class InvalidTransitionException extends RuntimeException {

    public InvalidTransitionException(String message) {
        super(message);
    }
}
