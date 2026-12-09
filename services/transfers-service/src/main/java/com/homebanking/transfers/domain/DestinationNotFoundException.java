package com.homebanking.transfers.domain;

/** Destination account not in the replica (404 DESTINATION_NOT_FOUND). */
public class DestinationNotFoundException extends RuntimeException {

    public DestinationNotFoundException() {
        super("DestinationNotFoundException");
    }
}
