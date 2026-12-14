package com.homebanking.payments.domain;

/** State of a payment (docs/EVENTS.md, "Payment saga"). */
public enum PaymentStatus {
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
