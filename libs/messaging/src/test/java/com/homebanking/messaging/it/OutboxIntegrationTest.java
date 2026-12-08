package com.homebanking.messaging.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;

import com.homebanking.contracts.v1.DebitAccount;
import com.homebanking.contracts.v1.UserRegistered;
import com.homebanking.messaging.it.app.MessagingTestApplication;
import com.homebanking.messaging.outbox.OutboxMessage;
import com.homebanking.messaging.outbox.OutboxWriter;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

class OutboxIntegrationTest extends MessagingIntegrationTestSupport {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    OutboxWriter outboxWriter;

    @AfterEach
    void clearMdc() {
        org.slf4j.MDC.clear();
    }

    private static UserRegistered user(String email) {
        return new UserRegistered(UUID.randomUUID(), email, "Some Name", Instant.parse("2026-12-07T10:00:00Z"));
    }

    // AC-000-04
    @Test
    void writeInCommittedTransaction_isPublishedWithKeyPayloadAndAllEnvelopeHeaders() {
        String key = UUID.randomUUID().toString();
        UserRegistered event = user("commit@example.com");
        Instant before = Instant.now();

        transactionTemplate.executeWithoutResult(s -> outboxWriter.write(MessagingTestApplication.OUTBOX_COMMIT, key, event));

        try (KafkaTestConsumer probe = KafkaTestConsumer.forTopics(broker, MessagingTestApplication.OUTBOX_COMMIT)) {
            await().atMost(KAFKA_TIMEOUT).until(() -> probe.withKey(key).size() == 1);
            ConsumerRecord<String, String> record = probe.withKey(key).getFirst();

            assertThat(JSON.readValue(record.value(), UserRegistered.class)).isEqualTo(event);

            Map<String, String> headers = KafkaTestConsumer.headers(record);
            assertThat(headers).containsKeys("messageId", "messageType", "correlationId", "causationId", "occurredAt");
            assertThat(headers).doesNotContainKey("replyTo");
            UUID.fromString(headers.get("messageId"));
            assertThat(headers.get("messageType")).isEqualTo("UserRegistered.v1");
            assertThat(headers.get("correlationId")).isNotBlank();
            assertThat(headers.get("causationId")).isNotBlank();
            Instant occurredAt = Instant.parse(headers.get("occurredAt"));
            assertThat(occurredAt).isBetween(before.minusSeconds(1), Instant.now());
        }

        // publishedAt is set once the broker acknowledged
        await().atMost(KAFKA_TIMEOUT).untilAsserted(() ->
                assertThat(outboxRows(MessagingTestApplication.OUTBOX_COMMIT, key))
                        .singleElement().extracting(OutboxMessage::getPublishedAt).isNotNull());
    }

    // AC-000-04 (D-04: commands carry replyTo; amounts as "100.00")
    @Test
    void commandWrittenWithReplyTo_isPublishedWithReplyToHeaderAndStringAmount() {
        String key = "0000000001-" + UUID.randomUUID();
        UUID op = UUID.randomUUID();
        DebitAccount command = new DebitAccount(op, UUID.randomUUID(), "0000000001", null,
                new BigDecimal("100"), "ARS", "TRANSFER_OUT", "Rent");

        transactionTemplate.executeWithoutResult(s ->
                outboxWriter.write(MessagingTestApplication.OUTBOX_COMMAND, key, command, "transfers.replies"));

        try (KafkaTestConsumer probe = KafkaTestConsumer.forTopics(broker, MessagingTestApplication.OUTBOX_COMMAND)) {
            await().atMost(KAFKA_TIMEOUT).until(() -> probe.withKey(key).size() == 1);
            ConsumerRecord<String, String> record = probe.withKey(key).getFirst();
            Map<String, String> headers = KafkaTestConsumer.headers(record);
            assertThat(headers).containsKeys("messageId", "messageType", "correlationId", "causationId", "occurredAt");
            assertThat(headers.get("messageType")).isEqualTo("DebitAccount.v1");
            assertThat(headers.get("replyTo")).isEqualTo("transfers.replies");
            assertThat(record.value()).contains("\"amount\":\"100.00\"");
            assertThat(JSON.readValue(record.value(), DebitAccount.class)).isEqualTo(command);
        }
    }

    // AC-000-04
    @Test
    void writeInRolledBackTransaction_isNeverPublished() {
        String key = UUID.randomUUID().toString();
        UserRegistered rolledBack = user("rolledback@example.com");
        UserRegistered committed = user("marker@example.com");

        transactionTemplate.executeWithoutResult(s -> {
            outboxWriter.write(MessagingTestApplication.OUTBOX_ROLLBACK, key, rolledBack);
            s.setRollbackOnly();
        });
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(s -> {
            outboxWriter.write(MessagingTestApplication.OUTBOX_ROLLBACK, key, user("exception@example.com"));
            throw new IllegalStateException("business failure");
        })).isInstanceOf(IllegalStateException.class);
        // written after the rolled-back ones: the relay publishes in creation order, so once this one is on the
        // topic, the rolled-back ones would already be there if they had been published
        transactionTemplate.executeWithoutResult(s -> outboxWriter.write(MessagingTestApplication.OUTBOX_ROLLBACK, key, committed));

        try (KafkaTestConsumer probe = KafkaTestConsumer.forTopics(broker, MessagingTestApplication.OUTBOX_ROLLBACK)) {
            await().atMost(KAFKA_TIMEOUT).until(() -> !probe.withKey(key).isEmpty());
            List<ConsumerRecord<String, String>> records = probe.withKey(key);
            assertThat(records).hasSize(1);
            assertThat(JSON.readValue(records.getFirst().value(), UserRegistered.class)).isEqualTo(committed);
        }
        assertThat(outboxRows(MessagingTestApplication.OUTBOX_ROLLBACK, key)).hasSize(1);
    }

    // AC-000-04 (SPEC-000 §3: published in creation order)
    @Test
    void rowsArePublishedInCreationOrder() {
        String key = UUID.randomUUID().toString();
        List<UserRegistered> events = List.of(user("a@example.com"), user("b@example.com"), user("c@example.com"),
                user("d@example.com"), user("e@example.com"));
        for (UserRegistered event : events) {
            transactionTemplate.executeWithoutResult(s -> outboxWriter.write(MessagingTestApplication.OUTBOX_ORDER, key, event));
        }

        try (KafkaTestConsumer probe = KafkaTestConsumer.forTopics(broker, MessagingTestApplication.OUTBOX_ORDER)) {
            await().atMost(KAFKA_TIMEOUT).until(() -> probe.withKey(key).size() >= events.size());
            List<UserRegistered> received = probe.withKey(key).stream()
                    .map(r -> JSON.readValue(r.value(), UserRegistered.class)).distinct().toList();
            assertThat(received).containsExactlyElementsOf(events);
        }
    }

    // AC-000-05
    @Test
    void writeOutsideTransaction_throwsAndWritesNothing() {
        String key = UUID.randomUUID().toString();

        assertThatThrownBy(() -> outboxWriter.write(MessagingTestApplication.OUTBOX_MISC, key, user("x@example.com")))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> outboxWriter.write(MessagingTestApplication.OUTBOX_MISC, key,
                new DebitAccount(UUID.randomUUID(), UUID.randomUUID(), "0000000001", null, BigDecimal.TEN, "ARS",
                        "TRANSFER_OUT", "x"), "transfers.replies"))
                .isInstanceOf(RuntimeException.class);

        assertThat(outboxRows(MessagingTestApplication.OUTBOX_MISC, key)).isEmpty();
    }

    // D-04: messageType resolved from MessageTypes; unknown payload class -> exception
    @Test
    void writeOfUnknownPayloadClass_throws() {
        String key = UUID.randomUUID().toString();
        record NotAContract(String value) {
        }

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(s ->
                outboxWriter.write(MessagingTestApplication.OUTBOX_MISC, key, new NotAContract("x"))))
                .isInstanceOf(RuntimeException.class);
        assertThat(outboxRows(MessagingTestApplication.OUTBOX_MISC, key)).isEmpty();
    }

    // D-04: messageId is a new UUID per message
    @Test
    void everyWrittenMessage_getsItsOwnMessageId() {
        String key = UUID.randomUUID().toString();
        transactionTemplate.executeWithoutResult(s -> {
            outboxWriter.write(MessagingTestApplication.OUTBOX_MISC, key, user("one@example.com"));
            outboxWriter.write(MessagingTestApplication.OUTBOX_MISC, key, user("two@example.com"));
        });

        try (KafkaTestConsumer probe = KafkaTestConsumer.forTopics(broker, MessagingTestApplication.OUTBOX_MISC)) {
            await().atMost(KAFKA_TIMEOUT).until(() -> probe.withKey(key).size() >= 2);
            List<String> ids = probe.withKey(key).stream().map(r -> KafkaTestConsumer.headers(r).get("messageId")).toList();
            assertThat(ids).doesNotHaveDuplicates().allSatisfy(UUID::fromString);
        }
    }
}
