package com.homebanking.fixeddeposits.domain;

/** Capital + interest would exceed 1000000.00, the command limit of accounts-service (422 PAYOUT_ABOVE_MAXIMUM). */
public class PayoutAboveMaximumException extends RuntimeException {

    public PayoutAboveMaximumException() {
        super("PayoutAboveMaximumException");
    }
}
