package com.homebanking.contracts.v1;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.homebanking.contracts.Amounts;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** {@code TransferFailed.v1} on {@code transfers.events}, key = transferId. */
public record TransferFailed(
        UUID transferId,
        String sourceAccountNumber,
        String destinationAccountNumber,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount,
        String currency,
        String reason,
        boolean compensated,
        Instant failedAt) {

    public TransferFailed {
        amount = Amounts.normalize(amount);
    }
}
