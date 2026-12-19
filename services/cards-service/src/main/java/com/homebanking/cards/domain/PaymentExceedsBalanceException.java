package com.homebanking.cards.domain;

/** The payment is above the outstanding of the last statement (422 PAYMENT_EXCEEDS_BALANCE). */
public class PaymentExceedsBalanceException extends RuntimeException {

    public PaymentExceedsBalanceException() {
        super("PaymentExceedsBalanceException");
    }
}
