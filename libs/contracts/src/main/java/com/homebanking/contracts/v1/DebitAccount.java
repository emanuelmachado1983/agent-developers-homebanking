package com.homebanking.contracts.v1;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.homebanking.contracts.Amounts;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * {@code DebitAccount.v1} command on {@code accounts.commands}, key = accountNumber.
 * {@code operationId} is the idempotency key of the money movement.
 * {@code requestedBy} is the userId that must own the account, or {@code null} when no ownership check applies.
 */
public record DebitAccount(
        UUID operationId,
        UUID sagaId,
        String accountNumber,
        UUID requestedBy,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount,
        String currency,
        String entryType,
        String description) {

    public DebitAccount {
        amount = Amounts.normalize(amount);
    }
}
