package com.homebanking.fixeddeposits.application.port.in;

/** A reply names a sagaId that is not a known fixed deposit: an invalid message (straight to the DLT). */
public class UnknownFixedDepositException extends RuntimeException {

    public UnknownFixedDepositException() {
        super("Reply for an unknown fixed deposit");
    }
}
