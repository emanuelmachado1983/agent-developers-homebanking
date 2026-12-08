package com.homebanking.messaging;

import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.Headers;

import java.nio.charset.StandardCharsets;

/**
 * Kafka header names of the message envelope (docs/EVENTS.md, "Envelope"). Values are UTF-8 strings.
 */
public final class EnvelopeHeaders {

    public static final String MESSAGE_ID = "messageId";
    public static final String MESSAGE_TYPE = "messageType";
    public static final String CORRELATION_ID = "correlationId";
    public static final String CAUSATION_ID = "causationId";
    public static final String OCCURRED_AT = "occurredAt";
    /** Commands only. */
    public static final String REPLY_TO = "replyTo";

    private EnvelopeHeaders() {
    }

    /** @return the value of the last header with that name as a UTF-8 string, or {@code null} if absent */
    public static String read(Headers headers, String name) {
        if (headers == null) {
            return null;
        }
        Header header = headers.lastHeader(name);
        if (header == null || header.value() == null) {
            return null;
        }
        return new String(header.value(), StandardCharsets.UTF_8);
    }
}
