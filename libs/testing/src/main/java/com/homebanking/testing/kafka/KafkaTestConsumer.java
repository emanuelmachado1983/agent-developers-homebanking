package com.homebanking.testing.kafka;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.utils.KafkaTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A plain consumer (String key, raw JSON String value) on an embedded broker, reading from the beginning of the given
 * topics. Use it to assert the exact payload and envelope headers of produced messages.
 * <pre>{@code
 * try (KafkaTestConsumer consumer = KafkaTestConsumer.subscribe(broker, "accounts.events")) {
 *     await().untilAsserted(() -> assertThat(consumer.poll()).hasSize(1));
 *     ConsumerRecord<String, String> record = consumer.records().getFirst();
 *     assertThat(KafkaTestConsumer.headers(record)).containsKeys("messageId", "messageType", "correlationId");
 * }
 * }</pre>
 */
public final class KafkaTestConsumer implements AutoCloseable {

    private final Consumer<String, String> consumer;
    private final List<ConsumerRecord<String, String>> records = new ArrayList<>();

    private KafkaTestConsumer(Consumer<String, String> consumer) {
        this.consumer = consumer;
    }

    /** Subscribes with a fresh consumer group, from the earliest offset. */
    public static KafkaTestConsumer subscribe(EmbeddedKafkaBroker broker, String... topics) {
        Map<String, Object> props = KafkaTestUtils.consumerProps(broker, "test-" + UUID.randomUUID(), true);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        Consumer<String, String> consumer = new KafkaConsumer<>(props, new StringDeserializer(), new StringDeserializer());
        consumer.subscribe(List.of(topics));
        return new KafkaTestConsumer(consumer);
    }

    /** Polls once (up to 500 ms) and returns every record received so far. */
    public List<ConsumerRecord<String, String>> poll() {
        consumer.poll(Duration.ofMillis(500)).forEach(records::add);
        return records();
    }

    /** Every record received so far, in arrival order. */
    public List<ConsumerRecord<String, String>> records() {
        return List.copyOf(records);
    }

    /** Headers of a record as name → UTF-8 value (last value wins). */
    public static Map<String, String> headers(ConsumerRecord<?, ?> record) {
        Map<String, String> headers = new LinkedHashMap<>();
        for (Header header : record.headers()) {
            headers.put(header.key(), header.value() == null ? null : new String(header.value(), StandardCharsets.UTF_8));
        }
        return headers;
    }

    @Override
    public void close() {
        consumer.close();
    }
}
