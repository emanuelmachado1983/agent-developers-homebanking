package com.homebanking.fixeddeposits.domain;

/** The amount is under the minimum of the currency (422 AMOUNT_BELOW_MINIMUM). */
public class AmountBelowMinimumException extends RuntimeException {

    public AmountBelowMinimumException() {
        super("AmountBelowMinimumException");
    }
}
