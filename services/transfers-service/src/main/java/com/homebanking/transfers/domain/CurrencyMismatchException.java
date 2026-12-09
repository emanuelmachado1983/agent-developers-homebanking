package com.homebanking.transfers.domain;

/** Source and destination currencies differ (422 CURRENCY_MISMATCH). */
public class CurrencyMismatchException extends RuntimeException {

    public CurrencyMismatchException() {
        super("CurrencyMismatchException");
    }
}
