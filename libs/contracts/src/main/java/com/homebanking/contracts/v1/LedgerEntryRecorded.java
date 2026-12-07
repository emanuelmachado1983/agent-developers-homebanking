package com.homebanking.contracts.v1;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.homebanking.contracts.Amounts;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * {@code LedgerEntryRecorded.v1} on {@code accounts.events}, key = accountNumber.
 * {@code entryType}: DEPOSIT, WITHDRAWAL, TRANSFER_OUT, TRANSFER_IN, TRANSFER_REVERSAL.
 * {@code reference}: id of the business operation (e.g. transferId), null for deposits/withdrawals.
 */
public record LedgerEntryRecorded(
        UUID entryId,
        String accountNumber,
        UUID ownerId,
        String entryType,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount,
        String currency,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal balanceAfter,
        String description,
        String reference,
        Instant recordedAt) {

    public LedgerEntryRecorded {
        amount = Amounts.normalize(amount);
        balanceAfter = Amounts.normalize(balanceAfter);
    }
}
