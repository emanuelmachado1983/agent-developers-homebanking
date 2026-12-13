package com.homebanking.fixeddeposits.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * What this service knows about an account, filled from {@code AccountOpened.v1}. Only for the synchronous validation
 * of the POST; accounts-service always has the last word (ownership, currency, funds).
 */
public record AccountReplica(String accountNumber, UUID ownerId, Currency currency) {

    public AccountReplica {
        Objects.requireNonNull(accountNumber, "accountNumber must not be null");
        Objects.requireNonNull(ownerId, "ownerId must not be null");
        Objects.requireNonNull(currency, "currency must not be null");
    }

    public boolean isOwnedBy(UUID userId) {
        return ownerId.equals(userId);
    }
}
