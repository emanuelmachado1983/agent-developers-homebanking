package com.homebanking.messaging;

import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.Headers;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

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

    /**
     * H-6: a {@code messageId} must be a UUID (docs/EVENTS.md) in its canonical textual form: 8-4-4-4-12 hex digits,
     * either case. {@link java.util.UUID#fromString(String)} is not used because it also accepts non-canonical forms
     * such as {@code 1-1-1-1-1}.
     */
    public static final Pattern MESSAGE_ID_FORMAT =
            Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    private EnvelopeHeaders() {
    }

    /** @return {@code true} if the value is a valid {@code messageId}: a canonical UUID (H-6) */
    public static boolean isValidMessageId(String value) {
        return value != null && MESSAGE_ID_FORMAT.matcher(value).matches();
    }

    /**
     * H-10: a {@code messageId} is accepted in either letter case (the same UUID is the same message). It is
     * normalised to lowercase before deduplication, in the MDC and as {@code causationId}.
     *
     * @return the valid {@code messageId} in lowercase, or {@code null} if it is not a valid messageId (H-6)
     */
    public static String normalizeMessageId(String value) {
        return isValidMessageId(value) ? value.toLowerCase(Locale.ROOT) : null;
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
