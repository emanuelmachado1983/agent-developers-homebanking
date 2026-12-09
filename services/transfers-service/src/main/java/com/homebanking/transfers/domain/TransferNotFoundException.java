package com.homebanking.transfers.domain;

/** The transfer does not exist or the caller cannot see it (404 TRANSFER_NOT_FOUND). */
public class TransferNotFoundException extends RuntimeException {

    public TransferNotFoundException() {
        super("TransferNotFoundException");
    }
}
