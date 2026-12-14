package com.homebanking.payments.application.port.out;

import com.homebanking.payments.domain.PaymentAction;

/** Publishes what a payment change requires, through the outbox, inside the caller's transaction. */
public interface PaymentMessagePublisher {

    /** Commands to accounts-service; {@code GaveUp} sends nothing. */
    void publish(PaymentAction action);
}
