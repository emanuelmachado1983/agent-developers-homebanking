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
 *     written while processing it is linked to it;</li>
 *     <li>rejects a null value (tombstone) with {@link InvalidMessageException} (H-3): the Kafka client never passes a
 *     null value to the deserializer, so this is the first point where it can be stopped. The exception goes to the
 *     container's error handler, so the record lands in {@code <topic>-dlt} without retries and never reaches the
 *     listener. Records already on a DLT topic are not rejected again.</li>
 * </ul>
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
        put(CorrelationContext.MESSAGE_ID, messageId);
        put(CorrelationContext.CAUSATION_ID, messageId);
        if (record.value() == null && !isDeadLetterTopic(record.topic())) {
            throw new InvalidMessageException("Null value (tombstone) is not a valid message");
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

    private static void put(String key, String value) {
        if (value != null && !value.isBlank()) {
            MDC.put(key, value);
        }
    }

    private static void clear() {
        MDC.remove(CorrelationContext.CORRELATION_ID);
        MDC.remove(CorrelationContext.CAUSATION_ID);
        MDC.remove(CorrelationContext.MESSAGE_ID);
    }
}
