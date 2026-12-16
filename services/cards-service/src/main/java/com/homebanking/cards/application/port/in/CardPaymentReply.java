package com.homebanking.cards.application.port.in;

import java.util.UUID;

/**
 * A reply of accounts-service on {@code cards.replies}. {@code reason} is only set on rejections.
 * {@code messageId} is the reply's message id (deduplication).
 */
public record CardPaymentReply(String messageId, UUID operationId, UUID sagaId, String reason) {
}
