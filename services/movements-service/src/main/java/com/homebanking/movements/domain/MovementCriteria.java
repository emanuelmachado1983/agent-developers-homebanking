package com.homebanking.movements.domain;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Filters of a statement query. Always restricted to {@code ownerId}. {@code from} is inclusive, {@code to} is
 * exclusive (half-open UTC range). Null fields and an empty set of entry types mean "no filter".
 */
public record MovementCriteria(UUID ownerId, String accountNumber, Instant from, Instant to,
                               Set<EntryType> entryTypes) {

    public MovementCriteria {
        if (ownerId == null) {
            throw new IllegalArgumentException("ownerId is required");
        }
        entryTypes = entryTypes == null ? Set.of() : Set.copyOf(entryTypes);
    }
}
