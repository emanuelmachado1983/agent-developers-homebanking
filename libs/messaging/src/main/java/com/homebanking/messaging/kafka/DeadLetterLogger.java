package com.homebanking.messaging.kafka;

import com.homebanking.messaging.EnvelopeHeaders;
import com.homebanking.messaging.InvalidMessageException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.errors.SerializationException;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.support.KafkaHeaders;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Set;

/**
 * D-16: logs at ERROR every record being sent to a dead-letter topic (right before the publish), with {@code messageId}, {@code messageType},
 * {@code correlationId}, the original topic, the topic it failed on and the failure reason. Never the payload.
 * Header values and the reason are untrusted: control characters are replaced and they are truncated.
 */
public final class DeadLetterLogger {

    private static final Logger log = LoggerFactory.getLogger(DeadLetterLogger.class);
    private static final int MAX_VALUE_LENGTH = 100;
    private static final int MAX_REASON_LENGTH = 500;
    /** H-9: how many causes {@link #reason(Throwable)} follows at most. */
    static final int MAX_CAUSE_DEPTH = 32;

    private DeadLetterLogger() {
    }

    /**
     * @param record   the record that failed (as consumed)
     * @param dltTopic the dead-letter topic it is being sent to
     * @param failure  why it failed
     */
    public static void logSentToDlt(ConsumerRecord<?, ?> record, String dltTopic, Throwable failure) {
        // Logged right before the publish (H-9): "Sending", not "sent".
        log.error("Sending message to DLT {}: messageId={}, messageType={}, correlationId={}, originalTopic={}, "
                        + "failedOn={}, reason={}",
                dltTopic,
                header(record, EnvelopeHeaders.MESSAGE_ID),
                header(record, EnvelopeHeaders.MESSAGE_TYPE),
                header(record, EnvelopeHeaders.CORRELATION_ID),
                originalTopic(record),
                record.topic(),
                reason(failure));
    }

    /**
     * The main topic of the record: the first original-topic header added when it was forwarded to a retry topic
     * ({@code kafka_original-topic} for non-blocking retries, {@code kafka_dlt-original-topic} for a plain
     * {@code DeadLetterPublishingRecoverer}), or its own topic when it failed on the main topic.
     */
    static String originalTopic(ConsumerRecord<?, ?> record) {
        for (String name : new String[]{KafkaHeaders.ORIGINAL_TOPIC, KafkaHeaders.DLT_ORIGINAL_TOPIC}) {
            Iterator<Header> forwarded = record.headers().headers(name).iterator();
            if (forwarded.hasNext()) {
                Header first = forwarded.next();
                if (first.value() != null) {
                    return sanitize(new String(first.value(), StandardCharsets.UTF_8), MAX_VALUE_LENGTH);
                }
            }
        }
        return record.topic();
    }

    /**
     * The failure reason: our own validation messages ({@link InvalidMessageException}, the envelope deserializer's
     * {@link SerializationException}) when present, otherwise the root cause (the deepest one reached). Class name +
     * message. The cause walk is bounded (H-9): at most {@value #MAX_CAUSE_DEPTH} causes, and it stops at a cause
     * already seen (cycles).
     */
    static String reason(Throwable failure) {
        if (failure == null) {
            return "unknown";
        }
        Throwable chosen = null;
        Throwable root = failure;
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        int depth = 0;
        for (Throwable t = failure; t != null && depth <= MAX_CAUSE_DEPTH && seen.add(t); t = t.getCause(), depth++) {
            if (chosen == null && (t instanceof InvalidMessageException || t instanceof SerializationException)) {
                chosen = t;
            }
            root = t;
        }
        Throwable reason = chosen != null ? chosen : root;
        String message = reason.getMessage();
        return sanitize(reason.getClass().getSimpleName() + (message == null ? "" : ": " + message), MAX_REASON_LENGTH);
    }

    private static String header(ConsumerRecord<?, ?> record, String name) {
        String value = EnvelopeHeaders.read(record.headers(), name);
        return value == null ? "none" : sanitize(value, MAX_VALUE_LENGTH);
    }

    private static String sanitize(String value, int maxLength) {
        String cleaned = value.replaceAll("\\p{Cntrl}", "?");
        return cleaned.length() > maxLength ? cleaned.substring(0, maxLength) + "..." : cleaned;
    }
}
