package com.homebanking.messaging.it.outage;

import org.apache.kafka.clients.producer.ProducerInterceptor;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.header.Header;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Test producer interceptor: records every send attempt (by {@code messageId} header) before the producer even
 * looks for the broker, so a test can count how many times the outbox relay tried to publish each row.
 */
public class SendCountingInterceptor implements ProducerInterceptor<Object, Object> {

    /** messageId of every attempted send, in attempt order (all contexts of the JVM; ids are unique per test). */
    public static final List<String> ATTEMPTS = new CopyOnWriteArrayList<>();
    private static final Map<String, Integer> COUNTS = new ConcurrentHashMap<>();

    public static int attemptsOf(String messageId) {
        return COUNTS.getOrDefault(messageId, 0);
    }

    @Override
    public ProducerRecord<Object, Object> onSend(ProducerRecord<Object, Object> record) {
        Header header = record.headers().lastHeader("messageId");
        if (header != null && header.value() != null) {
            String messageId = new String(header.value(), StandardCharsets.UTF_8);
            ATTEMPTS.add(messageId);
            COUNTS.merge(messageId, 1, Integer::sum);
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
