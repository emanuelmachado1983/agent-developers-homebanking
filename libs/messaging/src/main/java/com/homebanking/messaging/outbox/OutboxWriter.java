package com.homebanking.messaging.outbox;

import com.homebanking.contracts.MessageTypes;
import com.homebanking.messaging.EnvelopeHeaders;
import com.homebanking.messaging.correlation.CorrelationContext;
import jakarta.persistence.EntityManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Writes a message to the outbox inside the caller's transaction. Never sends to Kafka: the {@link OutboxRelay} does,
 * after the transaction commits. If the transaction rolls back, the row disappears and nothing is published.
 * <p>
 * Envelope headers are captured at write time (D-03, D-04): {@code messageId} (new UUID), {@code messageType} (from
 * {@link MessageTypes} by the payload's class), {@code correlationId} and {@code causationId} (from the MDC, see
 * {@link CorrelationContext}), {@code occurredAt} (now) and {@code replyTo} (commands only). Without a correlation
 * context the message starts its own flow: both ids default to its own {@code messageId}.
 */
public class OutboxWriter {

    private final EntityManager entityManager;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public OutboxWriter(EntityManager entityManager, JsonMapper jsonMapper, Clock clock) {
        this.entityManager = entityManager;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    /** Writes an event. @return the {@code messageId} */
    public UUID write(String topic, String key, Object payload) {
        return doWrite(topic, key, payload, null);
    }

    /** Writes a command whose reply must be sent to {@code replyTo}. @return the {@code messageId} */
    public UUID write(String topic, String key, Object payload, String replyTo) {
        if (replyTo == null || replyTo.isBlank()) {
            throw new IllegalArgumentException("replyTo must not be blank");
        }
        return doWrite(topic, key, payload, replyTo);
    }

    private UUID doWrite(String topic, String key, Object payload, String replyTo) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException(
                    "OutboxWriter.write must be called inside an existing read-write transaction");
        }
        if (topic == null || topic.isBlank()) {
            throw new IllegalArgumentException("topic must not be blank");
        }
        Objects.requireNonNull(payload, "payload must not be null");
        String messageType = MessageTypes.typeOf(payload.getClass())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unknown message class (not in MessageTypes): " + payload.getClass().getName()));

        UUID messageId = UUID.randomUUID();
        Instant now = clock.instant();
        String correlationId = orDefault(CorrelationContext.correlationId(), messageId.toString());
        String causationId = orDefault(CorrelationContext.causationId(), messageId.toString());

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put(EnvelopeHeaders.MESSAGE_ID, messageId.toString());
        headers.put(EnvelopeHeaders.MESSAGE_TYPE, messageType);
        headers.put(EnvelopeHeaders.CORRELATION_ID, correlationId);
        headers.put(EnvelopeHeaders.CAUSATION_ID, causationId);
        headers.put(EnvelopeHeaders.OCCURRED_AT, now.toString());
        if (replyTo != null) {
            headers.put(EnvelopeHeaders.REPLY_TO, replyTo);
        }

        entityManager.persist(new OutboxMessage(topic, key, messageType,
                jsonMapper.writeValueAsString(payload), jsonMapper.writeValueAsString(headers), now));
        return messageId;
    }

    private static String orDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
