package com.homebanking.messaging.it;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.PartitionInfo;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.utils.KafkaTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Plain Kafka clients that play "another service": a consumer that reads every partition of a topic from the
 * beginning (partition assignment, no consumer group) and a raw producer (no Spring, no interceptors).
 */
final class KafkaProbe implements AutoCloseable {

    private final KafkaConsumer<String, String> consumer;
    private final List<ConsumerRecord<String, String>> records = new ArrayList<>();

    private KafkaProbe(KafkaConsumer<String, String> consumer) {
        this.consumer = consumer;
    }

    static KafkaProbe consume(EmbeddedKafkaBroker broker, String... topics) {
        return consume(broker, List.of(topics));
    }

    static KafkaProbe consume(EmbeddedKafkaBroker broker, List<String> topics) {
        Map<String, Object> props = KafkaTestUtils.consumerProps(broker, "probe-" + UUID.randomUUID(), false);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        KafkaConsumer<String, String> consumer =
                new KafkaConsumer<>(props, new StringDeserializer(), new StringDeserializer());
        List<TopicPartition> partitions = new ArrayList<>();
        for (String topic : topics) {
            for (PartitionInfo partition : consumer.partitionsFor(topic, Duration.ofSeconds(60))) {
                partitions.add(new TopicPartition(topic, partition.partition()));
            }
        }
        consumer.assign(partitions);
        consumer.seekToBeginning(partitions);
        return new KafkaProbe(consumer);
    }

    List<ConsumerRecord<String, String>> poll() {
        consumer.poll(Duration.ofMillis(300)).forEach(records::add);
        return List.copyOf(records);
    }

    List<ConsumerRecord<String, String>> withKey(String key) {
        return poll().stream().filter(r -> key.equals(r.key())).toList();
    }

    /**
     * Reads every assigned partition up to the end offsets as they are <em>now</em> (not a single short poll), so an
     * absence assertion on the result is reliable for everything written before this call.
     */
    List<ConsumerRecord<String, String>> drainToEnd() {
        Set<TopicPartition> partitions = consumer.assignment();
        Map<TopicPartition, Long> end = consumer.endOffsets(partitions, Duration.ofSeconds(30));
        await().atMost(Duration.ofSeconds(60)).until(() -> {
            poll();
            return partitions.stream().allMatch(p -> consumer.position(p, Duration.ofSeconds(10)) >= end.get(p));
        });
        return List.copyOf(records);
    }

    @Override
    public void close() {
        consumer.close();
    }

    static Map<String, String> headers(ConsumerRecord<?, ?> record) {
        Map<String, String> headers = new LinkedHashMap<>();
        for (Header header : record.headers()) {
            headers.put(header.key(), header.value() == null ? null : new String(header.value(), StandardCharsets.UTF_8));
        }
        return headers;
    }

    static List<String> headerValues(ConsumerRecord<?, ?> record, String name) {
        List<String> values = new ArrayList<>();
        for (Header header : record.headers().headers(name)) {
            values.add(new String(header.value(), StandardCharsets.UTF_8));
        }
        return values;
    }

    /** Sends a raw record (a {@code null} value is a tombstone) with the given headers and waits for the ack. */
    static void send(EmbeddedKafkaBroker broker, String topic, String key, byte[] value, Map<String, String> headers) {
        Map<String, Object> props = KafkaTestUtils.producerProps(broker);
        try (KafkaProducer<String, byte[]> producer =
                     new KafkaProducer<>(props, new StringSerializer(), new ByteArraySerializer())) {
            List<Header> kafkaHeaders = new ArrayList<>();
            headers.forEach((name, v) -> kafkaHeaders.add(new RecordHeader(name, v.getBytes(StandardCharsets.UTF_8))));
            producer.send(new ProducerRecord<>(topic, null, key, value, kafkaHeaders)).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Full envelope of an event coming from another service. */
    static Map<String, String> envelope(String messageId, String messageType, String correlationId) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("messageId", messageId);
        headers.put("messageType", messageType);
        headers.put("correlationId", correlationId);
        headers.put("causationId", UUID.randomUUID().toString());
        headers.put("occurredAt", java.time.Instant.now().toString());
        return headers;
    }

    /** Waits until a record with that key is on the topic and returns the first one. */
    static ConsumerRecord<String, String> awaitRecord(KafkaProbe probe, String key, Duration timeout) {
        await().atMost(timeout).until(() -> !probe.withKey(key).isEmpty());
        return probe.withKey(key).getFirst();
    }

    /** Retry topics derived from a main topic ({@code <topic>-retry}, {@code <topic>-retry-N}, custom suffixes). */
    static List<String> retryTopicsOf(EmbeddedKafkaBroker broker, String mainTopic) {
        Pattern retry = Pattern.compile(Pattern.quote(mainTopic) + "-(custom-)?retry(-\\d+)?");
        try (AdminClient admin = AdminClient.create(Map.of("bootstrap.servers", broker.getBrokersAsString()))) {
            return admin.listTopics().names().get(30, TimeUnit.SECONDS).stream()
                    .filter(name -> retry.matcher(name).matches())
                    .sorted()
                    .toList();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The record that reached the DLT failed on the main topic and was never forwarded to a retry topic:
     * <ul>
     *     <li>its original-topic header names the main topic;</li>
     *     <li>every retry topic of the main topic, read to its end <em>after</em> the DLT record arrived, has no
     *     record with that key (a retry hop always happens before the DLT write, so it would be there).</li>
     * </ul>
     */
    static void assertReachedDltWithoutRetries(EmbeddedKafkaBroker broker, String mainTopic, String key,
                                               ConsumerRecord<String, String> dead) {
        List<String> originalTopics = new ArrayList<>(headerValues(dead, KafkaHeaders.ORIGINAL_TOPIC));
        originalTopics.addAll(headerValues(dead, KafkaHeaders.DLT_ORIGINAL_TOPIC));
        assertThat(originalTopics).as("DLT record's original topic").isNotEmpty().containsOnly(mainTopic);

        List<String> retryTopics = retryTopicsOf(broker, mainTopic);
        assertThat(retryTopics).as("retry topics of " + mainTopic + " exist (the check is not vacuous)").isNotEmpty();
        try (KafkaProbe retry = consume(broker, retryTopics)) {
            assertThat(retry.drainToEnd()).as("never sent to a retry topic")
                    .noneMatch(r -> key.equals(r.key()));
        }
    }
}
