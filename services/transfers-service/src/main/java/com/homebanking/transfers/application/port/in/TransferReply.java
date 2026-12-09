package com.homebanking.transfers.application.port.in;

import java.util.UUID;

/**
 * A reply of accounts-service on {@code transfers.replies}. {@code reason} is only set on rejections.
 * {@code messageId} is the reply's message id (deduplication).
 */
public record TransferReply(String messageId, UUID operationId, UUID sagaId, String reason) {
}
