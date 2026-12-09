package com.homebanking.messaging.it;

import com.homebanking.messaging.it.app.MessagingTestApplication;
import com.homebanking.messaging.it.app.TestListeners;
import com.homebanking.messaging.outbox.OutboxMessage;
import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * H-10: a {@code messageId} header is accepted in either letter case and normalised to lowercase before
 * deduplication, in the MDC and as causationId (same UUID = same message).
 */
class MessageIdCaseIntegrationTest extends MessagingIntegrationTestSupport {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    TestListeners listeners;

    private static String userRegistered() {
        return "{\"userId\":\"" + UUID.randomUUID() + "\",\"email\":\"h10@example.com\","
                + "\"fullName\":\"H Ten\",\"registeredAt\":\"2026-12-08T10:00:00Z\"}";
    }

    private void send(String topic, String key, String messageId) {
        KafkaTestProducer.send(broker, topic, key, userRegistered().getBytes(StandardCharsets.UTF_8),
                KafkaTestProducer.envelope(messageId, "UserRegistered.v1", "corr-h10"));
    }

    // H-10: uppercase accepted (not invalid, listener called) and the effect happens once for upper + lower
    @Test
    void upperCaseMessageId_isAccepted_andDeduplicatedAgainstItsLowerCaseForm() {
        String lower = UUID.randomUUID().toString();
        String upper = lower.toUpperCase();
        String barrier = UUID.randomUUID().toString();
        String key = UUID.randomUUID().toString();

        send(MessagingTestApplication.IDEMPOTENT, key, upper);
        send(MessagingTestApplication.IDEMPOTENT, key, lower);
        send(MessagingTestApplication.IDEMPOTENT, key, upper);
        send(MessagingTestApplication.IDEMPOTENT, key, barrier);

        await().atMost(KAFKA_TIMEOUT).until(() -> listeners.deliveries.containsKey(barrier));
        assertThat(listeners.deliveries.getOrDefault(upper, 0) + listeners.deliveries.getOrDefault(lower, 0))
                .as("all three deliveries reached the listener (none went to the DLT)").isEqualTo(3);
        assertThat(listeners.effects.getOrDefault(upper, 0) + listeners.effects.getOrDefault(lower, 0))
                .as("same UUID in either case is the same message: one effect").isEqualTo(1);
    }

    // H-10: lowercase first, uppercase later
    @Test
    void lowerCaseThenUpperCase_isTheSameMessage() {
        String lower = UUID.randomUUID().toString();
        String barrier = UUID.randomUUID().toString();
        String key = UUID.randomUUID().toString();

        send(MessagingTestApplication.IDEMPOTENT, key, lower);
        send(MessagingTestApplication.IDEMPOTENT, key, lower.toUpperCase());
        send(MessagingTestApplication.IDEMPOTENT, key, barrier);

        await().atMost(KAFKA_TIMEOUT).until(() -> listeners.deliveries.containsKey(barrier));
        assertThat(listeners.effects.getOrDefault(lower, 0) + listeners.effects.getOrDefault(lower.toUpperCase(), 0))
                .isEqualTo(1);
    }

    // H-10: the MDC causationId and the causationId of produced messages are lowercase
    @Test
    void upperCaseMessageId_isLowerCasedInTheMdc_andAsCausationIdOfProducedMessages() {
        String lower = UUID.randomUUID().toString();
        String upper = lower.toUpperCase();
        String key = UUID.randomUUID().toString();

        send(MessagingTestApplication.CORRELATION_IN, key, upper);

        await().atMost(KAFKA_TIMEOUT).until(() -> listeners.observedMdc.containsKey(upper));
        assertThat(listeners.observedMdc.get(upper).get("causationId")).isEqualTo(lower);
        await().atMost(KAFKA_TIMEOUT).until(() -> !outboxRows(MessagingTestApplication.CORRELATION_OUT, key).isEmpty());
        OutboxMessage row = outboxRows(MessagingTestApplication.CORRELATION_OUT, key).getFirst();
        Map<?, ?> headers = JSON.readValue(row.getHeaders(), Map.class);
        assertThat(headers.get("causationId")).isEqualTo(lower);

        try (KafkaTestConsumer out = KafkaTestConsumer.forTopics(broker, MessagingTestApplication.CORRELATION_OUT)) {
            ConsumerRecord<String, String> produced = out.awaitRecord(key, KAFKA_TIMEOUT);
            assertThat(KafkaTestConsumer.headerValues(produced, "causationId")).containsExactly(lower);
            assertThat(KafkaTestConsumer.headerValues(produced, "messageId").getFirst())
                    .isEqualTo(KafkaTestConsumer.headerValues(produced, "messageId").getFirst().toLowerCase());
        }
    }

    // H-10 / H-6: mixed case is still a valid UUID; a non-hex character is still invalid (not accepted by H-10)
    @Test
    void mixedCaseMessageId_isAccepted() {
        String id = UUID.randomUUID().toString();
        StringBuilder mixed = new StringBuilder();
        for (int i = 0; i < id.length(); i++) {
            mixed.append(i % 2 == 0 ? Character.toUpperCase(id.charAt(i)) : id.charAt(i));
        }
        String key = UUID.randomUUID().toString();
        send(MessagingTestApplication.IDEMPOTENT, key, mixed.toString());

        await().atMost(KAFKA_TIMEOUT).until(() -> listeners.deliveries.containsKey(mixed.toString()));
        assertThat(listeners.effects.get(mixed.toString())).isEqualTo(1);
    }
}
