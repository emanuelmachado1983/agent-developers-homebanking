package com.homebanking.messaging.kafka;

import com.homebanking.messaging.EnvelopeHeaders;
import com.homebanking.messaging.InvalidMessageException;
import com.homebanking.messaging.correlation.CorrelationContext;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.MDC;
import org.springframework.kafka.listener.RecordInterceptor;

/**
 * Listener-side interceptor (runs on the listener thread for every record, retry and DLT topics included, before the
 * listener method):
 * <ul>
 *     <li>restores {@code correlationId} from the headers into the MDC, validated like the HTTP one (D-09, H-2): a
 *     missing or unsafe value is replaced by a new UUID;</li>
 *     <li>sets the incoming {@code messageId} as {@code messageId} and {@code causationId} (D-05), so every message
 *     written while processing it is linked to it, but only when it is a UUID (H-6): any other value never reaches
 *     the MDC nor the {@code causationId} of produced messages. It is normalised to lowercase (H-10);</li>
 *     <li>rejects a null value (tombstone) with {@link InvalidMessageException} (H-3): the Kafka client never passes a
 *     null value to the deserializer, so this is the first point where it can be stopped;</li>
 *     <li>rejects a missing {@code messageId} or one that is not a UUID with {@link InvalidMessageException} (H-6).</li>
 * </ul>
 * A rejection goes to the container's error handler, so the record lands in {@code <topic>-dlt} without retries and
 * never reaches the listener. Records already on a DLT topic are not rejected again.
 * <p>
 * Every listener container must include this interceptor (H-7): see {@code KafkaSafetyNets}.
 * The MDC is cleared after the record.
 */
public class CorrelationRecordInterceptor implements RecordInterceptor<Object, Object> {

    @Override
    public ConsumerRecord<Object, Object> intercept(ConsumerRecord<Object, Object> record,
                                                    Consumer<Object, Object> consumer) {
        clear();
        MDC.put(CorrelationContext.CORRELATION_ID, CorrelationContext.safeIdOrNew(
                EnvelopeHeaders.read(record.headers(), EnvelopeHeaders.CORRELATION_ID)));
        String messageId = EnvelopeHeaders.read(record.headers(), EnvelopeHeaders.MESSAGE_ID);
        // H-10: either letter case is accepted; the MDC (and so the causationId) always gets the lowercase form.
        String normalizedMessageId = EnvelopeHeaders.normalizeMessageId(messageId);
        boolean validMessageId = normalizedMessageId != null;
        if (validMessageId) {
            // H-6: only a UUID ever reaches the MDC (and so the causationId of messages written while processing it).
            MDC.put(CorrelationContext.MESSAGE_ID, normalizedMessageId);
            MDC.put(CorrelationContext.CAUSATION_ID, normalizedMessageId);
        }
        if (isDeadLetterTopic(record.topic())) {
            return record;
        }
        if (record.value() == null) {
            throw new InvalidMessageException("Null value (tombstone) is not a valid message");
        }
        if (!validMessageId) {
            // H-6: never quote the raw value (untrusted); the DLT log line shows the sanitized header.
            throw new InvalidMessageException(messageId == null
                    ? "Message without messageId header"
                    : "messageId header is not a UUID");
        }
        return record;
    }

    @Override
    public void afterRecord(ConsumerRecord<Object, Object> record, Consumer<Object, Object> consumer) {
        clear();
    }

    @Override
    public void clearThreadState(Consumer<?, ?> consumer) {
        clear();
    }

    private static boolean isDeadLetterTopic(String topic) {
        return topic != null && topic.endsWith(RetryDefaults.DLT_TOPIC_SUFFIX);
    }

    private static void clear() {
        MDC.remove(CorrelationContext.CORRELATION_ID);
        MDC.remove(CorrelationContext.CAUSATION_ID);
        MDC.remove(CorrelationContext.MESSAGE_ID);
    }
}
