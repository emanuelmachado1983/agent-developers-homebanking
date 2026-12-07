package com.homebanking.messaging.correlation;

import org.slf4j.MDC;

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

    private CorrelationContext() {
    }

    public static String correlationId() {
        return MDC.get(CORRELATION_ID);
    }

    public static String causationId() {
        return MDC.get(CAUSATION_ID);
    }
}
