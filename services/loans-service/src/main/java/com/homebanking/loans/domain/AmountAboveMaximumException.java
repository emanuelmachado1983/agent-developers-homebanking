package com.homebanking.loans.domain;

/** The amount is above the maximum (422 AMOUNT_ABOVE_MAXIMUM). */
public class AmountAboveMaximumException extends RuntimeException {

    public AmountAboveMaximumException() {
        super("AmountAboveMaximumException");
    }
}
