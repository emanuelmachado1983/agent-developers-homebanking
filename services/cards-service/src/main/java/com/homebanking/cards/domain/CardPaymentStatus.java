package com.homebanking.cards.domain;

/** State of a card payment (docs/EVENTS.md, "Card payment saga"). */
public enum CardPaymentStatus {
    PENDING,
    COMPLETED,
    FAILED,
    REQUIRES_ATTENTION;

    public boolean isFinal() {
        return this != PENDING;
    }

    /** A command was sent and its reply is awaited (so the step can time out). */
    public boolean isWaiting() {
        return this == PENDING;
    }
}
