package com.homebanking.messaging.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import com.homebanking.testing.kafka.DeadLetterAssertions;

import com.homebanking.messaging.it.app.MessagingTestApplication;
import com.homebanking.messaging.it.app.TestListeners;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * H-3: a null Kafka value (tombstone) is an invalid message: straight to {@code <topic>-dlt}, never retried, never
 * passed to the listener. Covered for a listener without annotation (global settings), one with
 * {@code @HomebankingRetryableTopic} and one with a plain {@code @RetryableTopic}.
 */
class TombstoneIntegrationTest extends MessagingIntegrationTestSupport {

    @Autowired
    TestListeners listeners;

    // H-3
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {MessagingTestApplication.GLOBAL_AMOUNTS, MessagingTestApplication.POISON,
            MessagingTestApplication.INVALID_PLAIN})
    void tombstoneWithEnvelope_neverReachesListener_isNotRetried_andLandsInDlt(String topic) {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, topic + "-dlt")) {
            KafkaTestProducer.send(broker, topic, key, (byte[]) null,
                    KafkaTestProducer.envelope(messageId, "UserRegistered.v1", UUID.randomUUID().toString()));

            ConsumerRecord<String, String> dead = dlt.awaitRecord(key, KAFKA_TIMEOUT);
            assertThat(dead.value()).as("still a tombstone on the DLT").isNull();
            assertThat(KafkaTestConsumer.headerValues(dead, "messageId")).contains(messageId);
            DeadLetterAssertions.assertReachedDltWithoutRetries(broker, topic, key, dead);
        }
        assertThat(listeners.attempts.get(messageId)).as("listener never invoked").isNull();
        assertThat(listeners.received.get(messageId)).isNull();
    }

    // H-3: a bare tombstone (no headers at all) too
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {MessagingTestApplication.GLOBAL_AMOUNTS, MessagingTestApplication.POISON})
    void bareTombstoneWithoutHeaders_landsInDltWithoutRetries(String topic) {
        String key = UUID.randomUUID().toString();
        int nullValuesBefore = (int) listeners.received.values().stream()
                .filter(v -> v == TestListeners.NULL_VALUE).count();
        try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, topic + "-dlt")) {
            KafkaTestProducer.send(broker, topic, key, (byte[]) null, Map.of());

            ConsumerRecord<String, String> dead = dlt.awaitRecord(key, KAFKA_TIMEOUT);
            assertThat(dead.value()).isNull();
            DeadLetterAssertions.assertReachedDltWithoutRetries(broker, topic, key, dead);
        }
        assertThat(listeners.attempts.get("none")).as("listener never invoked with a header-less record").isNull();
        assertThat(listeners.received.values().stream().filter(v -> v == TestListeners.NULL_VALUE).count())
                .as("no listener ever received a null value").isEqualTo(nullValuesBefore);
    }
}
