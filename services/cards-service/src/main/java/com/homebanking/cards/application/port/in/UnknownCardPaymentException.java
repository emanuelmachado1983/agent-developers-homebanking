package com.homebanking.cards.application.port.in;

/** A reply names a sagaId that is not a known card payment: an invalid message (straight to the DLT). */
public class UnknownCardPaymentException extends RuntimeException {

    public UnknownCardPaymentException() {
        super("Reply for an unknown card payment");
    }
}
