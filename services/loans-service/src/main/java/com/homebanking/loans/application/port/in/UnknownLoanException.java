package com.homebanking.loans.application.port.in;

/** A reply names a sagaId that is not a known loan: an invalid message (straight to the DLT). */
public class UnknownLoanException extends RuntimeException {

    public UnknownLoanException() {
        super("Reply for an unknown loan");
    }
}
