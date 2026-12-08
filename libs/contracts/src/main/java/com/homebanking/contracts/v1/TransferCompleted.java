package com.homebanking.contracts.v1;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.homebanking.contracts.Amounts;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** {@code TransferCompleted.v1} on {@code transfers.events}, key = transferId. */
public record TransferCompleted(
        UUID transferId,
        String sourceAccountNumber,
        String destinationAccountNumber,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount,
        String currency,
        Instant completedAt) {

    public TransferCompleted {
        amount = Amounts.normalize(amount);
    }
}
