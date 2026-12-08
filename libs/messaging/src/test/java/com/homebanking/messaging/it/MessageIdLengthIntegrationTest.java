package com.homebanking.messaging.it;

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

    // H-4: through a real listener (no annotation, global settings): DLT after one delivery, no effect, no retries
    @Test
    void messageWithTooLongMessageId_goesToDltAfterOneDelivery_withoutEffect() {
        String topic = MessagingTestApplication.IDEMPOTENT;
        String key = UUID.randomUUID().toString();
        String messageId = "h4-" + UUID.randomUUID() + "-" + "z".repeat(101);
        byte[] payload = ("{\"userId\":\"" + UUID.randomUUID() + "\",\"email\":\"long@example.com\","
                + "\"fullName\":\"Long\",\"registeredAt\":\"2026-12-07T10:00:00Z\"}").getBytes(StandardCharsets.UTF_8);

        try (KafkaProbe dlt = KafkaProbe.consume(broker, topic + "-dlt")) {
            KafkaProbe.send(broker, topic, key, payload,
                    KafkaProbe.envelope(messageId, "UserRegistered.v1", UUID.randomUUID().toString()));

            ConsumerRecord<String, String> dead = KafkaProbe.awaitRecord(dlt, key, KAFKA_TIMEOUT);
            assertThat(KafkaProbe.headerValues(dead, "messageId")).contains(messageId);
            assertThat(KafkaProbe.headerValues(dead, "kafka_exception-cause-fqcn"))
                    .as("rejected as an invalid message").contains(InvalidMessageException.class.getName());
            KafkaProbe.assertReachedDltWithoutRetries(broker, topic, key, dead);
        }
        assertThat(listeners.deliveries.get(messageId)).as("delivered once, not retried").isEqualTo(1);
        assertThat(listeners.effects.get(messageId)).as("no effect").isNull();
        assertThat(processedRows(messageId)).isZero();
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
