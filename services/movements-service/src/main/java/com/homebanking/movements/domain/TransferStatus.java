package com.homebanking.movements.domain;

/** How a transfer looks in the statement. A stored outcome is only {@code COMPLETED} or {@code FAILED}. */
public enum TransferStatus {
    IN_PROGRESS,
    COMPLETED,
    FAILED
}
