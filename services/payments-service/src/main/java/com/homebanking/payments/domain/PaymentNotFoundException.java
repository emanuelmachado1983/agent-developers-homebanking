package com.homebanking.payments.domain;

/** Unknown payment, or one that belongs to another user (404 PAYMENT_NOT_FOUND, identical). */
public class PaymentNotFoundException extends RuntimeException {

    public PaymentNotFoundException() {
        super("PaymentNotFoundException");
    }
}
