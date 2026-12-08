package com.homebanking.testing.kafka;

import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.utils.KafkaTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Sends raw records to an embedded broker as "another service" would, without Spring, serializers of the service or
 * interceptors: exact bytes and exact headers (including invalid ones), to test what a consumer does with them.
 * <pre>{@code
 * KafkaTestProducer.send(broker, "accounts.commands", accountNumber, json.getBytes(UTF_8),
 *         KafkaTestProducer.envelope(UUID.randomUUID().toString(), "DebitAccount.v1", correlationId));
 * }</pre>
 */
public final class KafkaTestProducer {

    private KafkaTestProducer() {
    }

    /**
     * Sends one record and waits for the broker acknowledgement.
     *
     * @param value   the raw value; {@code null} sends a tombstone
     * @param headers header name → UTF-8 value, in iteration order ({@code null} values are sent as null headers)
     */
    public static void send(EmbeddedKafkaBroker broker, String topic, String key, byte[] value,
                            Map<String, String> headers) {
        Map<String, Object> props = KafkaTestUtils.producerProps(broker);
        try (KafkaProducer<String, byte[]> producer =
                     new KafkaProducer<>(props, new StringSerializer(), new ByteArraySerializer())) {
            List<Header> kafkaHeaders = new ArrayList<>();
            headers.forEach((name, v) -> kafkaHeaders.add(
                    new RecordHeader(name, v == null ? null : v.getBytes(StandardCharsets.UTF_8))));
            producer.send(new ProducerRecord<>(topic, null, key, value, kafkaHeaders)).get(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while sending to " + topic, e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("Could not send to " + topic, e);
        }
    }

    /** Sends a UTF-8 JSON value. */
    public static void send(EmbeddedKafkaBroker broker, String topic, String key, String json,
                            Map<String, String> headers) {
        send(broker, topic, key, json == null ? null : json.getBytes(StandardCharsets.UTF_8), headers);
    }

    /**
     * A full envelope (docs/EVENTS.md) of an event coming from another service: the given {@code messageId},
     * {@code messageType} and {@code correlationId}, a random {@code causationId} and {@code occurredAt} = now.
     * The map is mutable, so a test can remove or change a header.
     */
    public static Map<String, String> envelope(String messageId, String messageType, String correlationId) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("messageId", messageId);
        headers.put("messageType", messageType);
        headers.put("correlationId", correlationId);
        headers.put("causationId", UUID.randomUUID().toString());
        headers.put("occurredAt", Instant.now().toString());
        return headers;
    }

    /** {@link #envelope(String, String, String)} plus {@code replyTo}, for a command. */
    public static Map<String, String> commandEnvelope(String messageId, String messageType, String correlationId,
                                                      String replyTo) {
        Map<String, String> headers = envelope(messageId, messageType, correlationId);
        headers.put("replyTo", replyTo);
        return headers;
    }
}
