package com.homebanking.messaging.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import com.homebanking.testing.kafka.DeadLetterAssertions;

import com.homebanking.messaging.it.app.MessagingTestApplication;
import com.homebanking.messaging.it.app.TestListeners;
import com.homebanking.messaging.it.app.TestListeners.Attempt;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** AC-000-08 + D-02 (3 attempts, 1 s → 2 s, -retry-0 / -retry-1 / -dlt) + D-07. */
class RetryAndDltIntegrationTest extends MessagingIntegrationTestSupport {

    /** Scheduling slack allowed below the configured back-off. */
    private static final long TOLERANCE_MS = 150;

    @Autowired
    TestListeners listeners;

    private static byte[] validUserRegistered() {
        return ("{\"userId\":\"" + UUID.randomUUID() + "\",\"email\":\"retry@example.com\","
                + "\"fullName\":\"Retry\",\"registeredAt\":\"2026-12-07T10:00:00Z\"}").getBytes(StandardCharsets.UTF_8);
    }

    private static ConsumerRecord<String, String> awaitOnDlt(KafkaTestConsumer dlt, String key) {
        await().atMost(KAFKA_TIMEOUT).until(() -> !dlt.withKey(key).isEmpty());
        return dlt.withKey(key).getFirst();
    }

    // AC-000-08
    @Test
    void messageThatAlwaysThrows_endsInDltAfterThreeAttempts_withBackoffOneThenTwoSeconds() {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        String correlationId = UUID.randomUUID().toString();
        byte[] payload = validUserRegistered();

        try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, MessagingTestApplication.ALWAYS_FAILS + "-dlt")) {
            KafkaTestProducer.send(broker, MessagingTestApplication.ALWAYS_FAILS, key, payload,
                    KafkaTestProducer.envelope(messageId, "UserRegistered.v1", correlationId));

            ConsumerRecord<String, String> dead = awaitOnDlt(dlt, key);
            assertThat(dead.value()).isEqualTo(new String(payload, StandardCharsets.UTF_8));
            assertThat(KafkaTestConsumer.headerValues(dead, "messageId")).contains(messageId);
            assertThat(KafkaTestConsumer.headerValues(dead, "correlationId")).contains(correlationId);
        }

        List<Attempt> attempts = listeners.attempts.get(messageId);
        assertThat(attempts).extracting(Attempt::topic).containsExactly(
                MessagingTestApplication.ALWAYS_FAILS,
                MessagingTestApplication.ALWAYS_FAILS + "-retry-0",
                MessagingTestApplication.ALWAYS_FAILS + "-retry-1");
        long firstBackoff = Duration.between(attempts.get(0).at(), attempts.get(1).at()).toMillis();
        long secondBackoff = Duration.between(attempts.get(1).at(), attempts.get(2).at()).toMillis();
        assertThat(firstBackoff).as("first back-off").isGreaterThanOrEqualTo(1000 - TOLERANCE_MS).isLessThan(2000);
        assertThat(secondBackoff).as("second back-off").isGreaterThanOrEqualTo(2000 - TOLERANCE_MS);
    }

    // AC-000-08 (D-02: retry topics suffixed by index, DLT suffix -dlt; no delay-suffixed topics)
    @Test
    void retryAndDltTopics_areSuffixedByIndex() throws Exception {
        try (AdminClient admin = AdminClient.create(Map.of("bootstrap.servers", broker.getBrokersAsString()))) {
            await().atMost(KAFKA_TIMEOUT).untilAsserted(() -> {
                Set<String> names = admin.listTopics().names().get(30, TimeUnit.SECONDS);
                assertThat(names).contains(
                        MessagingTestApplication.ALWAYS_FAILS + "-retry-0",
                        MessagingTestApplication.ALWAYS_FAILS + "-retry-1",
                        MessagingTestApplication.ALWAYS_FAILS + "-dlt");
            });
            Set<String> names = admin.listTopics().names().get(30, TimeUnit.SECONDS);
            assertThat(names).filteredOn(n -> n.startsWith(MessagingTestApplication.ALWAYS_FAILS + "-"))
                    .containsExactlyInAnyOrder(
                            MessagingTestApplication.ALWAYS_FAILS + "-retry-0",
                            MessagingTestApplication.ALWAYS_FAILS + "-retry-1",
                            MessagingTestApplication.ALWAYS_FAILS + "-dlt");
            Map<String, TopicDescription> described = admin.describeTopics(List.of(
                            MessagingTestApplication.ALWAYS_FAILS + "-retry-0",
                            MessagingTestApplication.ALWAYS_FAILS + "-retry-1",
                            MessagingTestApplication.ALWAYS_FAILS + "-dlt"))
                    .allTopicNames().get(30, TimeUnit.SECONDS);
            // EVENTS.md: all topics 3 partitions, replication factor 1
            described.values().forEach(d -> {
                assertThat(d.partitions()).as(d.name()).hasSize(3);
                assertThat(d.partitions().getFirst().replicas()).as(d.name()).hasSize(1);
            });
        }
    }

    // AC-000-08
    @Test
    void nonDeserializableMessage_goesToDltWithoutRetries() {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        byte[] garbage = "{not json at all".getBytes(StandardCharsets.UTF_8);

        assertGoesStraightToDlt(key, messageId, garbage,
                KafkaTestProducer.envelope(messageId, "UserRegistered.v1", UUID.randomUUID().toString()));
    }

    // AC-000-08 (unknown messageType cannot be deserialized)
    @Test
    void messageWithUnknownMessageType_goesToDltWithoutRetries() {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();

        assertGoesStraightToDlt(key, messageId, validUserRegistered(),
                KafkaTestProducer.envelope(messageId, "SomethingElse.v9", UUID.randomUUID().toString()));
    }

    // AC-000-08 (no messageType header: the record type cannot be chosen)
    @Test
    void messageWithoutMessageType_goesToDltWithoutRetries() {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        Map<String, String> headers = new HashMap<>(KafkaTestProducer.envelope(messageId, "x", UUID.randomUUID().toString()));
        headers.remove("messageType");

        assertGoesStraightToDlt(key, messageId, validUserRegistered(), headers);
    }

    private void assertGoesStraightToDlt(String key, String messageId, byte[] value, Map<String, String> headers) {
        try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, MessagingTestApplication.POISON + "-dlt")) {
            KafkaTestProducer.send(broker, MessagingTestApplication.POISON, key, value, headers);

            ConsumerRecord<String, String> dead = awaitOnDlt(dlt, key);
            assertThat(dead.value()).isEqualTo(new String(value, StandardCharsets.UTF_8));
            DeadLetterAssertions.assertReachedDltWithoutRetries(broker, MessagingTestApplication.POISON, key, dead);
        }
        assertThat(listeners.attempts.get(messageId)).as("listener never invoked").isNull();
    }

    // D-07 / AC-000-08: InvalidMessageException is not retryable
    @Test
    void invalidMessageException_goesToDltAfterOneAttempt() {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();

        try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, MessagingTestApplication.INVALID + "-dlt")) {
            KafkaTestProducer.send(broker, MessagingTestApplication.INVALID, key, validUserRegistered(),
                    KafkaTestProducer.envelope(messageId, "UserRegistered.v1", UUID.randomUUID().toString()));

            DeadLetterAssertions.assertReachedDltWithoutRetries(broker, MessagingTestApplication.INVALID, key,
                    awaitOnDlt(dlt, key));
        }
        assertThat(listeners.attempts.get(messageId)).hasSize(1);
    }

    // D-07: non-retryable for every @RetryableTopic, also one declared without the library's meta-annotation
    @Test
    void invalidMessageException_onPlainRetryableTopic_goesToDltAfterOneAttempt() {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();

        try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, MessagingTestApplication.INVALID_PLAIN + "-dlt")) {
            KafkaTestProducer.send(broker, MessagingTestApplication.INVALID_PLAIN, key, validUserRegistered(),
                    KafkaTestProducer.envelope(messageId, "UserRegistered.v1", UUID.randomUUID().toString()));

            DeadLetterAssertions.assertReachedDltWithoutRetries(broker, MessagingTestApplication.INVALID_PLAIN, key,
                    awaitOnDlt(dlt, key));
        }
        assertThat(listeners.attempts.get(messageId)).hasSize(1);
    }
}
