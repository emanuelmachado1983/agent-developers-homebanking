package com.homebanking.loans.application.port.out;

import com.homebanking.loans.domain.LoanAction;

/** Publishes what a loan change requires, through the outbox, inside the caller's transaction. */
public interface LoanMessagePublisher {

    /** Commands to accounts-service; {@code RequireAttention} and {@code GaveUp} send nothing. */
    void publish(LoanAction action);
}
