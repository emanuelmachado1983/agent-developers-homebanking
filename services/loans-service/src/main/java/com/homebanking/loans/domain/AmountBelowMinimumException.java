package com.homebanking.loans.domain;

/** The amount is under the minimum (422 AMOUNT_BELOW_MINIMUM). */
public class AmountBelowMinimumException extends RuntimeException {

    public AmountBelowMinimumException() {
        super("AmountBelowMinimumException");
    }
}
