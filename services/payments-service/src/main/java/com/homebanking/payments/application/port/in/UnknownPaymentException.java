package com.homebanking.payments.application.port.in;

/** A reply names a sagaId that is not a known payment: an invalid message (straight to the DLT). */
public class UnknownPaymentException extends RuntimeException {

    public UnknownPaymentException() {
        super("Reply for an unknown payment");
    }
}
