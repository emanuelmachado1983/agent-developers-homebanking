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
import org.springframework.context.ApplicationContext;
import org.springframework.kafka.retrytopic.RetryTopicConfiguration;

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

/**
 * D-13: the D-02 retry settings (3 attempts, 1 s → 2 s, {@code -retry-0}/{@code -retry-1}/{@code -dlt}, 3 partitions,
 * InvalidMessageException and deserialization errors not retried) apply to every {@code @KafkaListener} without any
 * annotation; a listener with its own {@code @RetryableTopic} uses its own settings.
 */
class GlobalRetrySettingsIntegrationTest extends MessagingIntegrationTestSupport {

    /** Scheduling slack allowed around the configured back-off. */
    private static final long TOLERANCE_MS = 150;

    private static final String FAILS = MessagingTestApplication.GLOBAL_FAILS;
    private static final String INVALID = MessagingTestApplication.GLOBAL_INVALID;
    private static final String AMOUNTS = MessagingTestApplication.GLOBAL_AMOUNTS;
    private static final String CUSTOM = MessagingTestApplication.CUSTOM_RETRY;

    @Autowired
    TestListeners listeners;

    @Autowired
    ApplicationContext context;

    private static byte[] validUserRegistered() {
        return ("{\"userId\":\"" + UUID.randomUUID() + "\",\"email\":\"global@example.com\","
                + "\"fullName\":\"Global\",\"registeredAt\":\"2026-12-07T10:00:00Z\"}").getBytes(StandardCharsets.UTF_8);
    }

    private static ConsumerRecord<String, String> awaitOnDlt(KafkaTestConsumer dlt, String key) {
        await().atMost(KAFKA_TIMEOUT).until(() -> !dlt.withKey(key).isEmpty());
        return dlt.withKey(key).getFirst();
    }

    private Set<String> topicNames(AdminClient admin) throws Exception {
        return admin.listTopics().names().get(30, TimeUnit.SECONDS);
    }

    // D-13 (libs/messaging provides the settings globally, as a RetryTopicConfiguration bean)
    @Test
    void messagingLibrary_providesAGlobalRetryTopicConfiguration() {
        assertThat(context.getBeansOfType(RetryTopicConfiguration.class)).isNotEmpty();
    }

    // D-13 + D-02
    @Test
    void listenerWithoutAnnotation_getsThreeAttemptsWithBackoffOneThenTwoSeconds_thenDlt() {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        String correlationId = UUID.randomUUID().toString();
        byte[] payload = validUserRegistered();

        try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, FAILS + "-dlt")) {
            KafkaTestProducer.send(broker, FAILS, key, payload,
                    KafkaTestProducer.envelope(messageId, "UserRegistered.v1", correlationId));

            ConsumerRecord<String, String> dead = awaitOnDlt(dlt, key);
            assertThat(dead.value()).isEqualTo(new String(payload, StandardCharsets.UTF_8));
            assertThat(KafkaTestConsumer.headerValues(dead, "messageId")).contains(messageId);
            assertThat(KafkaTestConsumer.headerValues(dead, "correlationId")).contains(correlationId);
        }

        List<Attempt> attempts = listeners.attempts.get(messageId);
        assertThat(attempts).extracting(Attempt::topic).containsExactly(FAILS, FAILS + "-retry-0", FAILS + "-retry-1");
        long firstBackoff = Duration.between(attempts.get(0).at(), attempts.get(1).at()).toMillis();
        long secondBackoff = Duration.between(attempts.get(1).at(), attempts.get(2).at()).toMillis();
        assertThat(firstBackoff).as("first back-off ~1 s").isGreaterThanOrEqualTo(1000 - TOLERANCE_MS).isLessThan(2000);
        assertThat(secondBackoff).as("second back-off ~2 s").isGreaterThanOrEqualTo(2000 - TOLERANCE_MS).isLessThan(4000);
    }

    // D-13 + D-02 (index suffixes, -dlt, 3 partitions, replication 1, for a listener without annotation)
    @Test
    void listenerWithoutAnnotation_hasRetryAndDltTopicsSuffixedByIndexWithThreePartitions() throws Exception {
        for (String topic : List.of(FAILS, INVALID, AMOUNTS)) {
            List<String> expected = List.of(topic + "-retry-0", topic + "-retry-1", topic + "-dlt");
            try (AdminClient admin = AdminClient.create(Map.of("bootstrap.servers", broker.getBrokersAsString()))) {
                await().atMost(KAFKA_TIMEOUT).untilAsserted(() -> assertThat(topicNames(admin)).containsAll(expected));
                assertThat(topicNames(admin)).as("no other derived topics for " + topic)
                        .filteredOn(n -> n.startsWith(topic + "-"))
                        .containsExactlyInAnyOrderElementsOf(expected);
                Map<String, TopicDescription> described =
                        admin.describeTopics(expected).allTopicNames().get(30, TimeUnit.SECONDS);
                described.values().forEach(d -> {
                    assertThat(d.partitions()).as(d.name()).hasSize(3);
                    assertThat(d.partitions().getFirst().replicas()).as(d.name()).hasSize(1);
                });
            }
        }
    }

    // D-13 + D-07
    @Test
    void listenerWithoutAnnotation_invalidMessageException_goesToDltAfterOneAttempt() {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();

        try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, INVALID + "-dlt")) {
            KafkaTestProducer.send(broker, INVALID, key, validUserRegistered(),
                    KafkaTestProducer.envelope(messageId, "UserRegistered.v1", UUID.randomUUID().toString()));

            DeadLetterAssertions.assertReachedDltWithoutRetries(broker, INVALID, key, awaitOnDlt(dlt, key));
        }
        assertThat(listeners.attempts.get(messageId)).hasSize(1);
    }

    // D-13 + AC-000-08: a non-deserializable message goes to the DLT without retries (listener without annotation)
    @Test
    void listenerWithoutAnnotation_nonDeserializableMessage_goesToDltWithoutRetries() {
        String messageId = UUID.randomUUID().toString();
        assertGoesStraightToDlt(messageId, "{not json at all".getBytes(StandardCharsets.UTF_8),
                KafkaTestProducer.envelope(messageId, "UserRegistered.v1", UUID.randomUUID().toString()));
    }

    // D-13 + AC-000-08 (unknown messageType)
    @Test
    void listenerWithoutAnnotation_unknownMessageType_goesToDltWithoutRetries() {
        String messageId = UUID.randomUUID().toString();
        assertGoesStraightToDlt(messageId, validUserRegistered(),
                KafkaTestProducer.envelope(messageId, "SomethingElse.v9", UUID.randomUUID().toString()));
    }

    // D-13 + AC-000-08 (no messageType header)
    @Test
    void listenerWithoutAnnotation_missingMessageType_goesToDltWithoutRetries() {
        String messageId = UUID.randomUUID().toString();
        Map<String, String> headers = new HashMap<>(KafkaTestProducer.envelope(messageId, "x", UUID.randomUUID().toString()));
        headers.remove("messageType");
        assertGoesStraightToDlt(messageId, validUserRegistered(), headers);
    }

    // D-13: a valid message on a listener without annotation is processed normally, once, on the main topic
    @Test
    void listenerWithoutAnnotation_validMessage_isProcessedOnceOnTheMainTopic() {
        String messageId = UUID.randomUUID().toString();
        KafkaTestProducer.send(broker, AMOUNTS, UUID.randomUUID().toString(), validUserRegistered(),
                KafkaTestProducer.envelope(messageId, "UserRegistered.v1", UUID.randomUUID().toString()));

        await().atMost(KAFKA_TIMEOUT).until(() -> listeners.received.containsKey(messageId));
        assertThat(listeners.attempts.get(messageId)).extracting(Attempt::topic).containsExactly(AMOUNTS);
    }

    private void assertGoesStraightToDlt(String messageId, byte[] value, Map<String, String> headers) {
        String key = UUID.randomUUID().toString();
        try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, AMOUNTS + "-dlt")) {
            KafkaTestProducer.send(broker, AMOUNTS, key, value, headers);

            ConsumerRecord<String, String> dead = awaitOnDlt(dlt, key);
            assertThat(dead.value()).isEqualTo(new String(value, StandardCharsets.UTF_8));
            DeadLetterAssertions.assertReachedDltWithoutRetries(broker, AMOUNTS, key, dead);
        }
        assertThat(listeners.attempts.get(messageId)).as("listener never invoked").isNull();
    }

    // D-13: a listener with its own @RetryableTopic (2 attempts, 300 ms, custom suffixes) overrides the global settings
    @Test
    void listenerWithOwnRetryableTopic_usesItsOwnSettings_notTheGlobalOnes() throws Exception {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();

        try (AdminClient admin = AdminClient.create(Map.of("bootstrap.servers", broker.getBrokersAsString()))) {
            await().atMost(KAFKA_TIMEOUT).untilAsserted(() ->
                    assertThat(topicNames(admin)).contains(CUSTOM + "-custom-dlt"));

            try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, CUSTOM + "-custom-dlt")) {
                KafkaTestProducer.send(broker, CUSTOM, key, validUserRegistered(),
                        KafkaTestProducer.envelope(messageId, "UserRegistered.v1", UUID.randomUUID().toString()));
                awaitOnDlt(dlt, key);
            }

            List<Attempt> attempts = listeners.attempts.get(messageId);
            assertThat(attempts).as("2 attempts (own setting), not 3").hasSize(2);
            assertThat(attempts.get(0).topic()).isEqualTo(CUSTOM);
            assertThat(attempts.get(1).topic()).startsWith(CUSTOM + "-custom-retry");
            long backoff = Duration.between(attempts.get(0).at(), attempts.get(1).at()).toMillis();
            // Upper bound: a non-blocking retry is never consumed before its due time (only later, under load), so
            // the global 1 s back-off can never produce a gap below 1000 ms. "< 1000 ms" is enough to tell the own
            // 300 ms back-off from the global one without the previous tight "< 850 ms" bound (flaky on a busy CI).
            assertThat(backoff).as("own 300 ms back-off, not the global 1 s")
                    .isGreaterThanOrEqualTo(300 - TOLERANCE_MS).isLessThan(1000);

            assertThat(topicNames(admin)).as("the global topics are not created for this listener")
                    .doesNotContain(CUSTOM + "-retry-0", CUSTOM + "-retry-1", CUSTOM + "-dlt");
        }
    }
}
