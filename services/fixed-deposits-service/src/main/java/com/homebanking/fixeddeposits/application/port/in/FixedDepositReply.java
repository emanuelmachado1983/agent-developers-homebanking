package com.homebanking.fixeddeposits.application.port.in;

import java.util.UUID;

/**
 * A reply of accounts-service on {@code fixed-deposits.replies}. {@code reason} is only set on rejections.
 * {@code messageId} is the reply's message id (deduplication).
 */
public record FixedDepositReply(String messageId, UUID operationId, UUID sagaId, String reason) {
}
