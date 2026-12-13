package com.homebanking.fixeddeposits.domain;

/**
 * A reply that does not fit the deposit's current state or step (duplicate, late or out of order). The domain rejects
 * it and leaves the deposit untouched; the caller decides what to do (the saga ignores it and logs at INFO).
 */
public class InvalidTransitionException extends RuntimeException {

    public InvalidTransitionException(String message) {
        super(message);
    }
}
