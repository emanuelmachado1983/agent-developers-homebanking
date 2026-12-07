package com.homebanking.contracts.v1;

import java.time.Instant;
import java.util.UUID;

/** {@code UserRegistered.v1} on {@code users.events}, key = userId. */
public record UserRegistered(UUID userId, String email, String fullName, Instant registeredAt) {
}
