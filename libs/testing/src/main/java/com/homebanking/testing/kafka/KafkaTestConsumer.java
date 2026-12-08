package com.homebanking.testing.kafka;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.utils.KafkaTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A plain consumer (String key, raw JSON String value) on an embedded broker, reading every partition of the given
 * topics from the beginning. It uses partition assignment, not a consumer group, so it does not wait for group
 * coordination (slow on a freshly started embedded broker). Use it to assert the exact payload and envelope headers
 * of produced messages.
 * <pre>{@code
 * try (KafkaTestConsumer consumer = KafkaTestConsumer.forTopics(broker, "accounts.events")) {
 *     await().untilAsserted(() -> assertThat(consumer.poll()).hasSize(1));
 *     ConsumerRecord<String, String> record = consumer.records().getFirst();
 *     assertThat(KafkaTestConsumer.headers(record)).containsKeys("messageId", "messageType", "correlationId");
 * }
 * }</pre>
 * Absence assertions ("no record with that key") must use {@link #drainToEnd()}, never a single {@link #poll()}.
 */
public final class KafkaTestConsumer implements AutoCloseable {

    private static final Duration METADATA_TIMEOUT = Duration.ofSeconds(60);
    private static final Duration DRAIN_TIMEOUT = Duration.ofSeconds(60);

    private final Consumer<String, String> consumer;
    private final List<ConsumerRecord<String, String>> records = new ArrayList<>();

    private KafkaTestConsumer(Consumer<String, String> consumer) {
        this.consumer = consumer;
    }

    /** Assigns every partition of the topics (which must exist) and seeks to the beginning. */
    public static KafkaTestConsumer forTopics(EmbeddedKafkaBroker broker, String... topics) {
        return forTopics(broker, List.of(topics));
    }

    /** Assigns every partition of the topics (which must exist) and seeks to the beginning. */
    public static KafkaTestConsumer forTopics(EmbeddedKafkaBroker broker, Collection<String> topics) {
        Map<String, Object> props = KafkaTestUtils.consumerProps(broker, "test-" + UUID.randomUUID(), false);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        Consumer<String, String> consumer = new KafkaConsumer<>(props, new StringDeserializer(), new StringDeserializer());
        try {
            List<TopicPartition> partitions = new ArrayList<>();
            for (String topic : topics) {
                for (PartitionInfo partition : consumer.partitionsFor(topic, METADATA_TIMEOUT)) {
                    partitions.add(new TopicPartition(topic, partition.partition()));
                }
            }
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
        } catch (RuntimeException e) {
            consumer.close();
            throw e;
        }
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

    /** Polls once and returns every record received so far with that key. */
    public List<ConsumerRecord<String, String>> withKey(String key) {
        return poll().stream().filter(r -> key.equals(r.key())).toList();
    }

    /**
     * Waits until a record with that key has been received and returns the first one.
     *
     * @throws AssertionError if none arrives within the timeout
     */
    public ConsumerRecord<String, String> awaitRecord(String key, Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            List<ConsumerRecord<String, String>> matching = withKey(key);
            if (!matching.isEmpty()) {
                return matching.getFirst();
            }
            if (System.nanoTime() > deadline) {
                throw new AssertionError("No record with key " + key + " on " + consumer.assignment()
                        + " within " + timeout);
            }
        }
    }

    /**
     * Reads every assigned partition up to its end offset as it is <em>now</em> (not a single short poll), so an
     * absence assertion on the result is reliable for everything written before this call.
     *
     * @return every record received so far
     * @throws AssertionError if the end offsets are not reached within 60 seconds
     */
    public List<ConsumerRecord<String, String>> drainToEnd() {
        Set<TopicPartition> partitions = consumer.assignment();
        Map<TopicPartition, Long> end = consumer.endOffsets(partitions, METADATA_TIMEOUT);
        long deadline = System.nanoTime() + DRAIN_TIMEOUT.toNanos();
        while (!reached(end)) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Could not read " + partitions + " to the end offsets " + end
                        + " within " + DRAIN_TIMEOUT);
            }
            poll();
        }
        return records();
    }

    private boolean reached(Map<TopicPartition, Long> end) {
        return end.entrySet().stream()
                .allMatch(e -> consumer.position(e.getKey(), METADATA_TIMEOUT) >= e.getValue());
    }

    /** Headers of a record as name → UTF-8 value (last value wins). */
    public static Map<String, String> headers(ConsumerRecord<?, ?> record) {
        Map<String, String> headers = new LinkedHashMap<>();
        for (Header header : record.headers()) {
            headers.put(header.key(), header.value() == null ? null : new String(header.value(), StandardCharsets.UTF_8));
        }
        return headers;
    }

    /** Every value of the header with that name, in order, as UTF-8 strings ({@code null} values skipped). */
    public static List<String> headerValues(ConsumerRecord<?, ?> record, String name) {
        List<String> values = new ArrayList<>();
        for (Header header : record.headers().headers(name)) {
            if (header.value() != null) {
                values.add(new String(header.value(), StandardCharsets.UTF_8));
            }
        }
        return values;
    }

    @Override
    public void close() {
        consumer.close();
    }
}
