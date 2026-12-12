package com.homebanking.movements.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * How a transfer ended, from {@code TransferCompleted.v1} / {@code TransferFailed.v1}. The failure reason is not
 * stored on purpose (D-004-10: the receiver must not see it).
 */
public record TransferOutcome(UUID transferId, String sourceAccountNumber, String destinationAccountNumber,
                              TransferStatus status, boolean compensated, Instant finishedAt) {

    public TransferOutcome {
        if (transferId == null || sourceAccountNumber == null || sourceAccountNumber.isBlank()
                || destinationAccountNumber == null || destinationAccountNumber.isBlank() || finishedAt == null) {
            throw new InvalidMovementDataException("Invalid transfer outcome: a required field is missing");
        }
        if (status != TransferStatus.COMPLETED && status != TransferStatus.FAILED) {
            throw new InvalidMovementDataException("Invalid transfer outcome: status must be COMPLETED or FAILED");
        }
    }
}
