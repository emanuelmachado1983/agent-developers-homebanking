package com.homebanking.messaging.it;

import com.homebanking.messaging.it.app.MessagingTestApplication;
import com.homebanking.messaging.it.app.TestListeners;
import com.homebanking.testing.kafka.DeadLetterAssertions;
import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * H-6: the Kafka {@code messageId} header must be a UUID (docs/EVENTS.md). Otherwise the message is invalid: straight
 * to {@code <topic>-dlt} (no retries), the listener is never called, and the raw value never reaches the MDC nor the
 * {@code causationId} of produced messages. A valid UUID is processed normally.
 */
@ExtendWith(OutputCaptureExtension.class)
class MessageIdUuidIntegrationTest extends MessagingIntegrationTestSupport {

    @Autowired
    TestListeners listeners;

    private static String userRegistered() {
        return "{\"userId\":\"" + UUID.randomUUID() + "\",\"email\":\"h6@example.com\","
                + "\"fullName\":\"H Six\",\"registeredAt\":\"2026-12-07T10:00:00Z\"}";
    }

    /** messageId values that are not a UUID (EVENTS.md): malformed, non-canonical, padded, injected, empty. */
    static Stream<String> invalidMessageIds() {
        String uuid = UUID.randomUUID().toString();
        return Stream.of(
                "not-a-uuid-" + UUID.randomUUID(),
                "1-1-1-1-1",
                "",
                " ",
                uuid.replace("-", ""),
                "{" + UUID.randomUUID() + "}",
                UUID.randomUUID() + " ",
                " " + UUID.randomUUID(),
                UUID.randomUUID() + "0",
                UUID.randomUUID().toString().substring(1),
                "g" + UUID.randomUUID().toString().substring(1),
                "urn:uuid:" + UUID.randomUUID(),
                UUID.randomUUID() + "\r\nFAKE-LOG-LINE " + UUID.randomUUID());
    }

    private ConsumerRecord<String, String> sendAndAwaitDlt(String topic, String key, Map<String, String> headers) {
        try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, topic + "-dlt")) {
            KafkaTestProducer.send(broker, topic, key, userRegistered().getBytes(StandardCharsets.UTF_8), headers);
            ConsumerRecord<String, String> dead = dlt.awaitRecord(key, KAFKA_TIMEOUT);
            DeadLetterAssertions.assertReachedDltWithoutRetries(broker, topic, key, dead);
            return dead;
        }
    }

    // H-6: listener without annotation (global settings): DLT without retries, listener never called, no effect
    @ParameterizedTest(name = "[{index}] ''{0}''")
    @MethodSource("invalidMessageIds")
    void nonUuidMessageId_globalSettingsListener_goesToDltWithoutRetries_listenerNeverCalled(String messageId) {
        String key = UUID.randomUUID().toString();
        ConsumerRecord<String, String> dead = sendAndAwaitDlt(MessagingTestApplication.IDEMPOTENT, key,
                KafkaTestProducer.envelope(messageId, "UserRegistered.v1", UUID.randomUUID().toString()));

        assertThat(KafkaTestConsumer.headerValues(dead, "messageId")).as("headers kept on the DLT").contains(messageId);
        assertThat(listeners.deliveries.get(messageId)).as("listener never called").isNull();
        assertThat(listeners.effects.get(messageId)).as("no effect").isNull();
    }

    // H-6: @HomebankingRetryableTopic and plain @RetryableTopic listeners too
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {MessagingTestApplication.POISON, MessagingTestApplication.INVALID_PLAIN})
    void nonUuidMessageId_annotatedListeners_goesToDltWithoutRetries_listenerNeverCalled(String topic) {
        for (String messageId : new String[]{"1-1-1-1-1-" + UUID.randomUUID(), "bad-" + UUID.randomUUID()}) {
            String key = UUID.randomUUID().toString();
            sendAndAwaitDlt(topic, key,
                    KafkaTestProducer.envelope(messageId, "UserRegistered.v1", UUID.randomUUID().toString()));
            assertThat(listeners.attempts.get(messageId)).as("listener never called for '%s'", messageId).isNull();
        }
    }

    // H-6: a message without messageId header is invalid too
    @Test
    void missingMessageIdHeader_goesToDltWithoutRetries_listenerNeverCalled() {
        int deliveriesWithoutId = listeners.deliveries.getOrDefault("none", 0);
        Map<String, String> headers = KafkaTestProducer.envelope("x", "UserRegistered.v1", UUID.randomUUID().toString());
        headers.remove("messageId");
        String key = UUID.randomUUID().toString();
        ConsumerRecord<String, String> dead = sendAndAwaitDlt(MessagingTestApplication.IDEMPOTENT, key, headers);

        assertThat(KafkaTestConsumer.headerValues(dead, "messageId")).isEmpty();
        assertThat(listeners.deliveries.getOrDefault("none", 0)).as("listener never called").isEqualTo(deliveriesWithoutId);
    }

    // H-6: a messageId header present with a null value is invalid too
    @Test
    void nullMessageIdHeaderValue_goesToDltWithoutRetries() {
        Map<String, String> headers = KafkaTestProducer.envelope(null, "UserRegistered.v1", UUID.randomUUID().toString());
        String key = UUID.randomUUID().toString();
        sendAndAwaitDlt(MessagingTestApplication.POISON, key, headers);
    }

    // H-6: the raw value never reaches the MDC nor the causationId of produced messages: the listener that writes a
    // follow-up message (causationId = incoming messageId) is never called, so nothing is produced for it
    @ParameterizedTest(name = "[{index}] ''{0}''")
    @MethodSource("invalidMessageIds")
    void nonUuidMessageId_isNeverUsedAsCausationId_andNothingIsProduced(String messageId) {
        String key = UUID.randomUUID().toString();
        try (KafkaTestConsumer out = KafkaTestConsumer.forTopics(broker, MessagingTestApplication.CORRELATION_OUT)) {
            sendAndAwaitDlt(MessagingTestApplication.CORRELATION_IN, key,
                    KafkaTestProducer.envelope(messageId, "UserRegistered.v1", UUID.randomUUID().toString()));

            assertThat(listeners.observedMdc.get(messageId)).as("listener never ran with it in the MDC").isNull();
            assertThat(outboxRows(MessagingTestApplication.CORRELATION_OUT, key)).as("nothing written").isEmpty();
            assertThat(out.drainToEnd()).as("nothing produced with that key or that causationId")
                    .noneMatch(r -> key.equals(r.key()))
                    .noneMatch(r -> KafkaTestConsumer.headerValues(r, "causationId").contains(messageId));
        }
    }

    // H-6 + D-16: a CRLF-injected messageId cannot forge a log line (the DLT log line is sanitized)
    @Test
    void crlfInjectedMessageId_cannotForgeALogLine(CapturedOutput output) {
        String marker = "FORGED" + UUID.randomUUID().toString().replace("-", "");
        String messageId = UUID.randomUUID() + "\r\n" + marker + " ERROR fake line";
        String key = UUID.randomUUID().toString();
        sendAndAwaitDlt(MessagingTestApplication.IDEMPOTENT, key,
                KafkaTestProducer.envelope(messageId, "UserRegistered.v1", UUID.randomUUID().toString()));

        await().atMost(Duration.ofSeconds(30)).until(() -> output.getAll().contains(marker));
        assertThat(output.getAll().lines().filter(l -> l.contains(marker)))
                .as("the injected text never starts a line of its own")
                .allMatch(l -> !l.stripLeading().startsWith(marker));
        assertThat(listeners.deliveries.get(messageId)).isNull();
    }

    // H-6 (regression): a valid UUID messageId is processed, and it is the causationId of the produced message
    @Test
    void uuidMessageId_isProcessed_andBecomesTheCausationId() {
        String messageId = UUID.randomUUID().toString();
        String key = UUID.randomUUID().toString();
        try (KafkaTestConsumer out = KafkaTestConsumer.forTopics(broker, MessagingTestApplication.CORRELATION_OUT)) {
            KafkaTestProducer.send(broker, MessagingTestApplication.CORRELATION_IN, key, userRegistered(),
                    KafkaTestProducer.envelope(messageId, "UserRegistered.v1", UUID.randomUUID().toString()));
            ConsumerRecord<String, String> followUp = out.awaitRecord(key, KAFKA_TIMEOUT);
            assertThat(KafkaTestConsumer.headerValues(followUp, "causationId")).containsExactly(messageId);
        }
        assertThat(listeners.observedMdc.get(messageId)).containsEntry("causationId", messageId);

        String idempotent = UUID.randomUUID().toString();
        KafkaTestProducer.send(broker, MessagingTestApplication.IDEMPOTENT, UUID.randomUUID().toString(),
                userRegistered(), KafkaTestProducer.envelope(idempotent, "UserRegistered.v1", UUID.randomUUID().toString()));
        await().atMost(KAFKA_TIMEOUT).until(() -> listeners.effects.containsKey(idempotent));
        assertThat(listeners.deliveries.get(idempotent)).isEqualTo(1);
    }
}
