package com.homebanking.fixeddeposits.application.port.out;

import com.homebanking.fixeddeposits.domain.FixedDepositAction;

/** Publishes what a deposit change requires, through the outbox, inside the caller's transaction. */
public interface FixedDepositMessagePublisher {

    /** Commands to accounts-service; {@code RequireAttention} and {@code GaveUp} send nothing. */
    void publish(FixedDepositAction action);
}
