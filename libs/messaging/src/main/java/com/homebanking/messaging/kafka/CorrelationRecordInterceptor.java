package com.homebanking.messaging.kafka;

import com.homebanking.messaging.EnvelopeHeaders;
import com.homebanking.messaging.correlation.CorrelationContext;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.MDC;
import org.springframework.kafka.listener.RecordInterceptor;

/**
 * Listener-side interceptor (runs on the listener thread for every record, retry and DLT topics included): restores
 * {@code correlationId} from the headers into the MDC and sets the incoming {@code messageId} as {@code messageId} and
 * {@code causationId} (D-05), so every message written while processing it is linked to it. Cleared after the record.
 */
public class CorrelationRecordInterceptor implements RecordInterceptor<Object, Object> {

    @Override
    public ConsumerRecord<Object, Object> intercept(ConsumerRecord<Object, Object> record,
                                                    Consumer<Object, Object> consumer) {
        clear();
        put(CorrelationContext.CORRELATION_ID, EnvelopeHeaders.read(record.headers(), EnvelopeHeaders.CORRELATION_ID));
        String messageId = EnvelopeHeaders.read(record.headers(), EnvelopeHeaders.MESSAGE_ID);
        put(CorrelationContext.MESSAGE_ID, messageId);
        put(CorrelationContext.CAUSATION_ID, messageId);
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
