package com.homebanking.messaging.kafka;

import com.homebanking.messaging.EnvelopeHeaders;
import com.homebanking.messaging.correlation.CorrelationContext;
import org.apache.kafka.clients.producer.ProducerInterceptor;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Kafka producer interceptor: adds the MDC correlation id as {@code correlationId} header when the record has none.
 * It never overwrites an existing header (outbox rows carry the value captured at write time, D-03).
 */
public class CorrelationIdProducerInterceptor implements ProducerInterceptor<Object, Object> {

    @Override
    public ProducerRecord<Object, Object> onSend(ProducerRecord<Object, Object> record) {
        if (record.headers().lastHeader(EnvelopeHeaders.CORRELATION_ID) == null) {
            String correlationId = CorrelationContext.correlationId();
            if (correlationId != null && !correlationId.isBlank()) {
                record.headers().add(EnvelopeHeaders.CORRELATION_ID, correlationId.getBytes(StandardCharsets.UTF_8));
            }
        }
        return record;
    }

    @Override
    public void onAcknowledgement(RecordMetadata metadata, Exception exception) {
        // nothing to do
    }

    @Override
    public void close() {
        // nothing to do
    }

    @Override
    public void configure(Map<String, ?> configs) {
        // nothing to configure
    }
}
