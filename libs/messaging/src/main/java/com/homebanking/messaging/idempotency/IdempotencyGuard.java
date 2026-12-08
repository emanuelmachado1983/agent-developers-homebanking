package com.homebanking.messaging.idempotency;

import com.homebanking.messaging.EnvelopeHeaders;
import com.homebanking.messaging.InvalidMessageException;
import jakarta.persistence.EntityManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;

/**
 * Deduplicates consumed messages by {@code messageId}. Call it first, inside the consumer's transaction:
 * <pre>{@code
 * if (!idempotencyGuard.markProcessed(messageId)) {
 *     return; // already processed: skip
 * }
 * // apply the effect in the same transaction
 * }</pre>
 * If the transaction rolls back, the mark is rolled back too, so a redelivery is processed again.
 */
public class IdempotencyGuard {

    private final EntityManager entityManager;
    private final Clock clock;

    public IdempotencyGuard(EntityManager entityManager, Clock clock) {
        this.entityManager = entityManager;
        this.clock = clock;
    }

    /**
     * @param messageId the {@code messageId} header in either letter case; it is recorded in lowercase (H-10)
     * @return {@code true} if this is the first time the message is processed (and records it), {@code false} if it
     * was already processed
     * @throws IllegalStateException   outside a read-write transaction
     * @throws InvalidMessageException if the messageId is missing, longer than the table can store (H-4) or not a
     *                                 UUID (H-6)
     */
    public boolean markProcessed(String messageId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException(
                    "IdempotencyGuard.markProcessed must be called inside the consumer's read-write transaction");
        }
        if (messageId == null || messageId.isBlank()) {
            throw new InvalidMessageException("Message without messageId header");
        }
        if (messageId.length() > ProcessedMessage.MESSAGE_ID_MAX_LENGTH) {
            // H-4: the table cannot store it; an invalid message (→ DLT), not a database error (→ retries).
            throw new InvalidMessageException("messageId longer than " + ProcessedMessage.MESSAGE_ID_MAX_LENGTH
                    + " characters (" + messageId.length() + ")");
        }
        String normalized = EnvelopeHeaders.normalizeMessageId(messageId);
        if (normalized == null) {
            // H-6: same rule as the record interceptor (which normally rejects it before the listener).
            throw new InvalidMessageException("messageId is not a UUID");
        }
        // H-10: the same UUID in another letter case is the same message.
        if (entityManager.find(ProcessedMessage.class, normalized) != null) {
            return false;
        }
        entityManager.persist(new ProcessedMessage(normalized, clock.instant()));
        // Fail now (and retry) if a concurrent consumer recorded the same id, instead of at commit.
        entityManager.flush();
        return true;
    }
}
