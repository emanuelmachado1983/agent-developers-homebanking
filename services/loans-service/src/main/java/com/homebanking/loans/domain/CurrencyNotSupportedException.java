package com.homebanking.loans.domain;

/** Loans are in ARS only (422 CURRENCY_NOT_SUPPORTED). */
public class CurrencyNotSupportedException extends RuntimeException {

    public CurrencyNotSupportedException() {
        super("CurrencyNotSupportedException");
    }
}
