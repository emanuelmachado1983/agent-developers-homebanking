package com.homebanking.cards.domain;

/** The purchase is above the available credit (422 INSUFFICIENT_CREDIT). */
public class InsufficientCreditException extends RuntimeException {

    public InsufficientCreditException() {
        super("InsufficientCreditException");
    }
}
