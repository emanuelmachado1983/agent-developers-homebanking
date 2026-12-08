package com.homebanking.messaging.it;

import com.homebanking.messaging.it.app.MessagingTestApplication;
import com.homebanking.messaging.it.app.TestListeners;
import com.homebanking.testing.kafka.DeadLetterAssertions;
import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * H-9: a payload with a duplicate JSON key is invalid (which value would win is ambiguous): straight to
 * {@code <topic>-dlt}, not retried, the listener is never called. Even when both values are valid on their own.
 */
class DuplicateJsonKeysIntegrationTest extends MessagingIntegrationTestSupport {

    @Autowired
    TestListeners listeners;

    /** The payload with {@code field} repeated at the end with {@code secondToken}. */
    private static String withDuplicate(String messageType, String field, String secondToken) {
        String json = EventsPayloads.render(EventsPayloads.valid(messageType));
        return json.substring(0, json.length() - 1) + ",\"" + field + "\":" + secondToken + "}";
    }

    static Stream<Arguments> duplicates() {
        return Stream.of(
                // two amounts, both well formatted
                Arguments.of("DebitAccount.v1", "amount", EventsPayloads.str("1.00")),
                // the same amount twice
                Arguments.of("DebitAccount.v1", "amount", EventsPayloads.str("100.00")),
                Arguments.of("AccountDebited.v1", "balanceAfter", EventsPayloads.str("999999.99")),
                Arguments.of("DebitAccount.v1", "accountNumber", EventsPayloads.str("0000000002")),
                Arguments.of("UserRegistered.v1", "userId", EventsPayloads.str(UUID.randomUUID().toString())),
                // an optional field repeated
                Arguments.of("DebitAccount.v1", "description", EventsPayloads.str("other")),
                // a duplicate of a required field, the second one null
                Arguments.of("UserRegistered.v1", "email", "null"));
    }

    private void assertStraightToDlt(String topic, String messageType, String json) {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, topic + "-dlt")) {
            KafkaTestProducer.send(broker, topic, key, EventsPayloads.bytes(json),
                    KafkaTestProducer.envelope(messageId, messageType, UUID.randomUUID().toString()));
            ConsumerRecord<String, String> dead = dlt.awaitRecord(key, KAFKA_TIMEOUT);
            assertThat(dead.value()).as("original payload kept").isEqualTo(json);
            DeadLetterAssertions.assertReachedDltWithoutRetries(broker, topic, key, dead);
        }
        assertThat(listeners.attempts.get(messageId)).as("listener never called").isNull();
        assertThat(listeners.received.get(messageId)).isNull();
    }

    // H-9: listener without annotation (global settings)
    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("duplicates")
    void duplicateKey_globalSettingsListener_goesToDltWithoutRetries(String type, String field, String second) {
        assertStraightToDlt(MessagingTestApplication.GLOBAL_AMOUNTS, type, withDuplicate(type, field, second));
    }

    // H-9: @HomebankingRetryableTopic listener
    @Test
    void duplicateAmount_homebankingRetryableTopicListener_goesToDltWithoutRetries() {
        assertStraightToDlt(MessagingTestApplication.POISON, "DebitAccount.v1",
                withDuplicate("DebitAccount.v1", "amount", EventsPayloads.str("200.00")));
    }

    // H-9: the duplicate as the first key (both copies before the other fields)
    @Test
    void duplicateKeyAtTheStart_goesToDltWithoutRetries() {
        String json = EventsPayloads.render(EventsPayloads.valid("DebitAccount.v1"));
        json = "{\"amount\":\"5.00\"," + json.substring(1);
        assertStraightToDlt(MessagingTestApplication.GLOBAL_AMOUNTS, "DebitAccount.v1", json);
    }

    // H-9 (regression): the same payload without the duplicate is processed
    @Test
    void sameFieldsWithoutDuplicate_isProcessed() {
        LinkedHashMap<String, String> fields = EventsPayloads.valid("DebitAccount.v1");
        String messageId = UUID.randomUUID().toString();
        KafkaTestProducer.send(broker, MessagingTestApplication.GLOBAL_AMOUNTS, UUID.randomUUID().toString(),
                EventsPayloads.bytes(EventsPayloads.render(fields)),
                KafkaTestProducer.envelope(messageId, "DebitAccount.v1", UUID.randomUUID().toString()));
        await().atMost(KAFKA_TIMEOUT).until(() -> listeners.received.containsKey(messageId));
        assertThat(listeners.attempts.get(messageId)).hasSize(1);
    }
}
