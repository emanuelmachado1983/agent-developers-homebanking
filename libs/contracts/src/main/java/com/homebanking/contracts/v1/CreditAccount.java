package com.homebanking.contracts.v1;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.homebanking.contracts.Amounts;

import java.math.BigDecimal;
import java.util.UUID;

/** {@code CreditAccount.v1} command on {@code accounts.commands}, key = accountNumber. */
public record CreditAccount(
        UUID operationId,
        UUID sagaId,
        String accountNumber,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount,
        String currency,
        String entryType,
        String description) {

    public CreditAccount {
        amount = Amounts.normalize(amount);
    }
}
