package com.homebanking.transfers.application.port.in;

/** A reply names a sagaId that is not a transfer of this service: an invalid message (no retries). */
public class UnknownTransferException extends RuntimeException {

    public UnknownTransferException() {
        super("Reply for an unknown transfer");
    }
}
