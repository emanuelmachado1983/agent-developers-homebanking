package com.homebanking.fixeddeposits.domain;

/** State of a fixed deposit (docs/EVENTS.md, "Fixed deposit sagas"). */
public enum FixedDepositStatus {
    PENDING,
    ACTIVE,
    MATURING,
    PAID,
    FAILED,
    REQUIRES_ATTENTION;

    public boolean isFinal() {
        return this == PAID || this == FAILED || this == REQUIRES_ATTENTION;
    }

    /** A command was sent and its reply is awaited (so the step can time out). {@code ACTIVE} waits for time. */
    public boolean isWaiting() {
        return this == PENDING || this == MATURING;
    }
}
