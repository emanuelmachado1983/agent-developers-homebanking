package com.homebanking.transfers.domain;

/** State of a transfer saga (docs/EVENTS.md diagram). */
public enum TransferStatus {
    PENDING,
    DEBITED,
    COMPENSATING,
    COMPLETED,
    FAILED,
    REQUIRES_ATTENTION;

    public boolean isFinal() {
        return this == COMPLETED || this == FAILED || this == REQUIRES_ATTENTION;
    }

    /** A command was sent and its reply is awaited (so the step can time out). */
    public boolean isWaiting() {
        return this == PENDING || this == DEBITED || this == COMPENSATING;
    }
}
