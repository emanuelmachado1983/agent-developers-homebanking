package com.homebanking.payments.domain;

/** The account's currency is not the one the biller accepts (422 CURRENCY_MISMATCH). */
public class CurrencyMismatchException extends RuntimeException {

    public CurrencyMismatchException() {
        super("CurrencyMismatchException");
    }
}
