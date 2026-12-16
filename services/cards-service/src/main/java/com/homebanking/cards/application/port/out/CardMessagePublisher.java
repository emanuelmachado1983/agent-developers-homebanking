package com.homebanking.cards.application.port.out;

import com.homebanking.cards.domain.CardPaymentAction;

/** Publishes what a payment change requires, through the outbox, inside the caller's transaction. */
public interface CardMessagePublisher {

    /** Commands to accounts-service; {@code GaveUp} sends nothing. */
    void publish(CardPaymentAction action);
}
