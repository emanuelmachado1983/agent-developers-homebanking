package com.homebanking.contracts.v1;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.homebanking.contracts.Amounts;

import java.math.BigDecimal;
import java.util.UUID;

/** {@code AccountDebited.v1} reply (accounts → replyTo), key = sagaId. */
public record AccountDebited(
        UUID operationId,
        UUID sagaId,
        String accountNumber,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal balanceAfter) {

    public AccountDebited {
        amount = Amounts.normalize(amount);
        balanceAfter = Amounts.normalize(balanceAfter);
    }
}
