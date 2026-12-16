package com.homebanking.cards.domain;

/** Cards only work with ARS accounts (422 CURRENCY_NOT_SUPPORTED). */
public class CurrencyNotSupportedException extends RuntimeException {

    public CurrencyNotSupportedException() {
        super("CurrencyNotSupportedException");
    }
}
