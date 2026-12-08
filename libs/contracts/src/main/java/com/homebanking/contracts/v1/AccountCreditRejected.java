package com.homebanking.contracts.v1;

import java.util.UUID;

/**
 * {@code AccountCreditRejected.v1} reply (accounts → replyTo), key = sagaId.
 * {@code reason}: ACCOUNT_NOT_FOUND, NOT_ACCOUNT_OWNER, CURRENCY_MISMATCH, INSUFFICIENT_FUNDS.
 */
public record AccountCreditRejected(UUID operationId, UUID sagaId, String accountNumber, String reason) {
}
