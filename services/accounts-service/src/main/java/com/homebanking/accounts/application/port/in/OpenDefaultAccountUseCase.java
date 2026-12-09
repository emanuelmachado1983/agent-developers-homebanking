package com.homebanking.accounts.application.port.in;

import java.util.UUID;

/**
 * Reacts to {@code UserRegistered.v1}: opens the user's default {@code CAJA_AHORRO} in {@code ARS}. Idempotent by
 * {@code messageId} and by the account itself (if the user already has it, nothing happens).
 */
public interface OpenDefaultAccountUseCase {

    void openDefaultAccount(String messageId, UUID userId);
}
