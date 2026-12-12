package com.homebanking.movements.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * What the statement needs to know about an account (its type). Unique by (accountNumber, ownerId). Never used for
 * money.
 */
public record AccountView(String accountNumber, UUID ownerId, String type, Currency currency, Instant openedAt) {

    public AccountView {
        if (accountNumber == null || accountNumber.isBlank() || ownerId == null || type == null || type.isBlank()
                || currency == null || openedAt == null) {
            throw new InvalidMovementDataException("Invalid account: a required field is missing");
        }
    }
}
