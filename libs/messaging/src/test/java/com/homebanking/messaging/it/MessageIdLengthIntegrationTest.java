package com.homebanking.messaging.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import com.homebanking.testing.kafka.DeadLetterAssertions;

import com.homebanking.messaging.InvalidMessageException;
import com.homebanking.messaging.idempotency.IdempotencyGuard;
import com.homebanking.messaging.it.app.MessagingTestApplication;
import com.homebanking.messaging.it.app.TestListeners;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * H-4: a {@code messageId} that the idempotency table cannot store is an invalid message
 * ({@code InvalidMessageException}, straight to the DLT), not a database error (which would be retried).
 * Not @Transactional: every step runs in its own transaction, as a consumer does.
 */
class MessageIdLengthIntegrationTest extends MessagingIntegrationTestSupport {

    private static final String TOO_LONG = "m".repeat(101);

    @Autowired
    IdempotencyGuard idempotencyGuard;

    @Autowired
    TestListeners listeners;

    private long processedRows(String messageId) {
        return transactionTemplate.execute(status -> entityManager
                .createQuery("select count(p) from ProcessedMessage p where p.messageId = :id", Long.class)
                .setParameter("id", messageId)
                .getSingleResult());
    }

    // H-4: the guard rejects it as an invalid message, not as a DB error
    @Test
    void markProcessed_withMessageIdLongerThanTheTableCanStore_throwsInvalidMessageException() {
        for (String messageId : new String[]{TOO_LONG, "x".repeat(5000)}) {
            assertThatThrownBy(() -> transactionTemplate.execute(s -> idempotencyGuard.markProcessed(messageId)))
                    .isInstanceOf(InvalidMessageException.class);
            assertThat(processedRows(messageId)).isZero();
        }
    }

    // H-4 + H-6: through a real listener (no annotation, global settings). A too-long messageId is not a UUID, so it
    // is rejected before the listener (H-6): DLT without retries, listener never invoked, no effect
    @Test
    void messageWithTooLongMessageId_goesToDltWithoutRetries_listenerNeverInvoked() {
        String topic = MessagingTestApplication.IDEMPOTENT;
        String key = UUID.randomUUID().toString();
        String messageId = "h4-" + UUID.randomUUID() + "-" + "z".repeat(101);
        byte[] payload = ("{\"userId\":\"" + UUID.randomUUID() + "\",\"email\":\"long@example.com\","
                + "\"fullName\":\"Long\",\"registeredAt\":\"2026-12-07T10:00:00Z\"}").getBytes(StandardCharsets.UTF_8);

        try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, topic + "-dlt")) {
            KafkaTestProducer.send(broker, topic, key, payload,
                    KafkaTestProducer.envelope(messageId, "UserRegistered.v1", UUID.randomUUID().toString()));

            ConsumerRecord<String, String> dead = dlt.awaitRecord(key, KAFKA_TIMEOUT);
            assertThat(KafkaTestConsumer.headerValues(dead, "messageId")).contains(messageId);
            assertThat(KafkaTestConsumer.headerValues(dead, "kafka_exception-cause-fqcn"))
                    .as("rejected as an invalid message").contains(InvalidMessageException.class.getName());
            DeadLetterAssertions.assertReachedDltWithoutRetries(broker, topic, key, dead);
        }
        assertThat(listeners.deliveries.get(messageId)).as("listener never invoked (H-6)").isNull();
        assertThat(listeners.effects.get(messageId)).as("no effect").isNull();
        assertThat(processedRows(messageId)).isZero();
    }

    // H-4/H-6 boundary: any non-UUID is rejected by the guard as an invalid message on both sides of the column
    // length (100 fits the table, 101 does not); a UUID (36 characters) is accepted
    @Test
    void markProcessed_withNonUuidOfLength100Or101_throwsInvalidMessageException_andUuidIsAccepted() {
        for (String messageId : new String[]{"a".repeat(100), "a".repeat(101)}) {
            assertThatThrownBy(() -> transactionTemplate.execute(s -> idempotencyGuard.markProcessed(messageId)))
                    .as("length %d", messageId.length())
                    .isInstanceOf(InvalidMessageException.class);
            assertThat(processedRows(messageId)).isZero();
        }
        String uuid = UUID.randomUUID().toString();
        assertThat(uuid).hasSize(36);
        Boolean first = transactionTemplate.execute(s -> idempotencyGuard.markProcessed(uuid));
        assertThat(first).isTrue();
        assertThat(processedRows(uuid)).isEqualTo(1);
    }

    // H-6: the guard applies the same rule as the consumer: any non-UUID is an invalid message, nothing stored
    @Test
    void markProcessed_withNonUuidMessageId_throwsInvalidMessageException() {
        for (String messageId : new String[]{"", " ", "not-a-uuid", "1-1-1-1-1", "msg-1",
                UUID.randomUUID().toString().replace("-", ""), "{" + UUID.randomUUID() + "}",
                UUID.randomUUID() + " ", UUID.randomUUID() + "\r\nINJECTED", UUID.randomUUID() + "0"}) {
            assertThatThrownBy(() -> transactionTemplate.execute(s -> idempotencyGuard.markProcessed(messageId)))
                    .as("messageId '%s'", messageId)
                    .isInstanceOf(InvalidMessageException.class);
            assertThat(processedRows(messageId)).isZero();
        }
    }

    // H-4 (regression): a normal UUID messageId is still processed once
    @Test
    void messageWithUuidMessageId_isStillProcessed() {
        String messageId = UUID.randomUUID().toString();
        Boolean first = transactionTemplate.execute(s -> idempotencyGuard.markProcessed(messageId));
        Boolean second = transactionTemplate.execute(s -> idempotencyGuard.markProcessed(messageId));
        assertThat(first).isTrue();
        assertThat(second).isFalse();
    }
}
