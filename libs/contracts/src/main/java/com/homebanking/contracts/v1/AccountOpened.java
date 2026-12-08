package com.homebanking.contracts.v1;

import java.time.Instant;
import java.util.UUID;

/** {@code AccountOpened.v1} on {@code accounts.events}, key = accountNumber. */
public record AccountOpened(String accountNumber, UUID ownerId, String type, String currency, Instant openedAt) {
}
