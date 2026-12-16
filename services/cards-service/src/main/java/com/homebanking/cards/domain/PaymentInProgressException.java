package com.homebanking.cards.domain;

/** Another payment of the card is PENDING (409 PAYMENT_IN_PROGRESS). */
public class PaymentInProgressException extends RuntimeException {

    public PaymentInProgressException() {
        super("PaymentInProgressException");
    }
}
