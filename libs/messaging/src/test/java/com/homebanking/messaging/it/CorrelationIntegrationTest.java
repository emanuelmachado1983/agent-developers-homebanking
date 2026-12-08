package com.homebanking.messaging.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;

import com.homebanking.contracts.v1.UserRegistered;
import com.homebanking.messaging.correlation.CorrelationIdFilter;
import com.homebanking.messaging.it.app.MessagingTestApplication;
import com.homebanking.messaging.it.app.TestListeners;
import com.homebanking.messaging.outbox.OutboxWriter;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CorrelationIntegrationTest extends MessagingIntegrationTestSupport {

    @Autowired
    OutboxWriter outboxWriter;

    @Autowired
    KafkaTemplate<Object, Object> kafkaTemplate;

    @Autowired
    TestListeners listeners;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ApplicationContext context;

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    private static UserRegistered user() {
        return new UserRegistered(UUID.randomUUID(), "corr@example.com", "Corr", Instant.now());
    }

    private ConsumerRecord<String, String> awaitSingle(String topic, String key) {
        try (KafkaTestConsumer probe = KafkaTestConsumer.forTopics(broker, topic)) {
            await().atMost(KAFKA_TIMEOUT).until(() -> !probe.withKey(key).isEmpty());
            List<ConsumerRecord<String, String>> records = probe.withKey(key);
            assertThat(records).hasSize(1);
            return records.getFirst();
        }
    }

    // AC-000-10 (D-03: captured at write time, published as stored by the relay thread)
    @Test
    void correlationIdInMdc_isInTheHeadersOfTheMessageWrittenToTheOutbox() {
        String key = UUID.randomUUID().toString();
        String correlationId = UUID.randomUUID().toString();
        String causationId = UUID.randomUUID().toString();
        MDC.put("correlationId", correlationId);
        MDC.put("causationId", causationId);

        transactionTemplate.executeWithoutResult(s -> outboxWriter.write(MessagingTestApplication.MDC_OUT, key, user()));
        MDC.clear();

        Map<String, String> headers = KafkaTestConsumer.headers(awaitSingle(MessagingTestApplication.MDC_OUT, key));
        assertThat(headers.get("correlationId")).isEqualTo(correlationId);
        assertThat(headers.get("causationId")).isEqualTo(causationId);
    }

    // AC-000-10 (producer interceptor)
    @Test
    void correlationIdInMdc_isAddedByTheProducerWhenTheRecordHasNone() throws Exception {
        String key = UUID.randomUUID().toString();
        String correlationId = UUID.randomUUID().toString();
        MDC.put("correlationId", correlationId);

        kafkaTemplate.send(new ProducerRecord<>(MessagingTestApplication.INTERCEPTOR, key, "{}")).get(30, TimeUnit.SECONDS);

        ConsumerRecord<String, String> record = awaitSingle(MessagingTestApplication.INTERCEPTOR, key);
        assertThat(KafkaTestConsumer.headerValues(record, "correlationId")).containsExactly(correlationId);
    }

    // D-03: the producer interceptor never overwrites a stored correlationId
    @Test
    void producerNeverOverwritesAnExistingCorrelationIdHeader() throws Exception {
        String key = UUID.randomUUID().toString();
        String stored = UUID.randomUUID().toString();
        MDC.put("correlationId", "another-flow");

        ProducerRecord<Object, Object> record = new ProducerRecord<>(MessagingTestApplication.INTERCEPTOR, key, "{}");
        record.headers().add(new RecordHeader("correlationId", stored.getBytes(StandardCharsets.UTF_8)));
        kafkaTemplate.send(record).get(30, TimeUnit.SECONDS);

        assertThat(KafkaTestConsumer.headerValues(awaitSingle(MessagingTestApplication.INTERCEPTOR, key), "correlationId"))
                .containsExactly(stored);
    }

    // AC-000-10 (restored when consuming) + D-05 (incoming messageId becomes the causation id)
    @Test
    void whenConsuming_correlationIdIsRestoredAndPropagatedWithIncomingMessageIdAsCausation() {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        String correlationId = UUID.randomUUID().toString();
        byte[] payload = ("{\"userId\":\"" + UUID.randomUUID() + "\",\"email\":\"in@example.com\","
                + "\"fullName\":\"In\",\"registeredAt\":\"2026-12-07T10:00:00Z\"}").getBytes(StandardCharsets.UTF_8);

        KafkaTestProducer.send(broker, MessagingTestApplication.CORRELATION_IN, key, payload,
                KafkaTestProducer.envelope(messageId, "UserRegistered.v1", correlationId));

        await().atMost(KAFKA_TIMEOUT).until(() -> listeners.observedMdc.containsKey(messageId));
        assertThat(listeners.observedMdc.get(messageId))
                .containsEntry("correlationId", correlationId)
                .containsEntry("causationId", messageId);

        Map<String, String> out = KafkaTestConsumer.headers(awaitSingle(MessagingTestApplication.CORRELATION_OUT, key));
        assertThat(out.get("correlationId")).isEqualTo(correlationId);
        assertThat(out.get("causationId")).isEqualTo(messageId);
        assertThat(out.get("messageId")).isNotEqualTo(messageId);
    }

    // AC-000-10 (HTTP flow: X-Correlation-Id -> MDC -> message headers) + D-05 (request id as causation id)
    @Test
    void httpRequestWithCorrelationId_propagatesItToTheProducedMessage() throws Exception {
        String key = UUID.randomUUID().toString();
        String correlationId = UUID.randomUUID().toString();

        mockMvc.perform(post("/test/outbox/" + key).header("X-Correlation-Id", correlationId))
                .andExpect(status().isOk());

        Map<String, String> headers = KafkaTestConsumer.headers(awaitSingle(MessagingTestApplication.HTTP_OUT, key));
        assertThat(headers.get("correlationId")).isEqualTo(correlationId);
        UUID.fromString(headers.get("causationId"));
        assertThat(headers.get("causationId")).isNotEqualTo(correlationId).isNotEqualTo(headers.get("messageId"));
    }

    // D-09 (missing X-Correlation-Id -> generated UUID) + D-05 (one request id per request)
    @Test
    void httpRequestsWithoutCorrelationId_getAGeneratedOneAndTheirOwnRequestId() throws Exception {
        String key1 = UUID.randomUUID().toString();
        String key2 = UUID.randomUUID().toString();

        mockMvc.perform(post("/test/outbox/" + key1)).andExpect(status().isOk());
        mockMvc.perform(post("/test/outbox/" + key2)).andExpect(status().isOk());

        Map<String, String> first = KafkaTestConsumer.headers(awaitSingle(MessagingTestApplication.HTTP_OUT, key1));
        Map<String, String> second = KafkaTestConsumer.headers(awaitSingle(MessagingTestApplication.HTTP_OUT, key2));
        UUID.fromString(first.get("correlationId"));
        UUID.fromString(second.get("correlationId"));
        UUID.fromString(first.get("causationId"));
        UUID.fromString(second.get("causationId"));
        assertThat(first.get("correlationId")).isNotEqualTo(second.get("correlationId"));
        assertThat(first.get("causationId")).isNotEqualTo(second.get("causationId"));
    }

    // D-09: the filter is active in servlet web apps
    @Test
    void correlationFilter_isRegisteredInAServletApp() {
        assertThat(context.getBeansOfType(CorrelationIdFilter.class)).hasSize(1);
    }
}
