package com.homebanking.transfers.application.port.out;

import com.homebanking.transfers.domain.TransferAction;

/** Publishes what a transfer change requires, through the outbox, inside the caller's transaction. */
public interface TransferMessagePublisher {

    /** Commands to accounts-service and final events; {@code RequireAttention} sends nothing. */
    void publish(TransferAction action);
}
