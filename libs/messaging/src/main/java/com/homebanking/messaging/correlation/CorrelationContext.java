package com.homebanking.messaging.correlation;

import org.slf4j.MDC;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * MDC keys used for traceability. The correlation id is the same across a whole business flow; the causation id is
 * the id of what caused the current work (the HTTP request id, or the {@code messageId} of the message being
 * consumed). Anything written to the outbox while this context is set inherits both.
 */
public final class CorrelationContext {

    public static final String CORRELATION_ID = "correlationId";
    public static final String CAUSATION_ID = "causationId";
    /** The {@code messageId} of the message being consumed (for logs). */
    public static final String MESSAGE_ID = "messageId";

    /**
     * Accepted correlation ids (D-09, H-2): UUIDs and similar ids. Anything else (missing, too long, control
     * characters, ...) is replaced by a new UUID, for {@code X-Correlation-Id} and for the Kafka {@code correlationId}
     * header alike.
     */
    public static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._:-]{1,64}");

    private CorrelationContext() {
    }

    /** @return {@code true} if the value can be used as correlation id as is */
    public static boolean isSafeId(String value) {
        return value != null && SAFE_ID.matcher(value).matches();
    }

    /** @return the value if it is a safe id, otherwise a new random UUID (D-09, H-2) */
    public static String safeIdOrNew(String value) {
        return isSafeId(value) ? value : UUID.randomUUID().toString();
    }

    public static String correlationId() {
        return MDC.get(CORRELATION_ID);
    }

    public static String causationId() {
        return MDC.get(CAUSATION_ID);
    }
}
