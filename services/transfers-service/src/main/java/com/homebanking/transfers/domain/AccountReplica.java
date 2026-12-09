package com.homebanking.transfers.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * What this service knows about an account, filled from {@code AccountOpened.v1}. Only for fast validation and for
 * "who can see this transfer"; accounts-service always has the last word.
 */
public record AccountReplica(String accountNumber, UUID ownerId, Currency currency, String status) {

    /** Stage 1 only has active accounts. */
    public static final String ACTIVE = "ACTIVE";

    public AccountReplica {
        Objects.requireNonNull(accountNumber, "accountNumber must not be null");
        Objects.requireNonNull(ownerId, "ownerId must not be null");
        Objects.requireNonNull(currency, "currency must not be null");
        Objects.requireNonNull(status, "status must not be null");
    }

    public boolean isOwnedBy(UUID userId) {
        return ownerId.equals(userId);
    }
}
