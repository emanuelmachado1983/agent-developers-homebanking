package com.homebanking.messaging.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;

import com.homebanking.messaging.it.app.MessagingTestApplication;
import com.homebanking.messaging.it.app.TestListeners;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * H-2: the Kafka {@code correlationId} restored into the MDC is validated like the HTTP {@code X-Correlation-Id}
 * (D-09): an invalid value is replaced. A missing one gets a generated UUID (D-09). The value used in the MDC is the
 * one propagated to the messages written while processing.
 */
class KafkaCorrelationIdValidationIntegrationTest extends MessagingIntegrationTestSupport {

    @Autowired
    TestListeners listeners;

    @Autowired
    MockMvc mockMvc;

    private static byte[] payload() {
        return ("{\"userId\":\"" + UUID.randomUUID() + "\",\"email\":\"h2@example.com\","
                + "\"fullName\":\"H2\",\"registeredAt\":\"2026-12-07T10:00:00Z\"}").getBytes(StandardCharsets.UTF_8);
    }

    private record Observed(String inMdc, String propagated) {
    }

    /** Sends a message to the correlation listener; a null value means "no correlationId header". */
    private Observed consumeWithCorrelationId(String correlationId) {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        Map<String, String> headers = new java.util.LinkedHashMap<>(
                KafkaTestProducer.envelope(messageId, "UserRegistered.v1", "placeholder"));
        if (correlationId == null) {
            headers.remove("correlationId");
        } else {
            headers.put("correlationId", correlationId);
        }
        try (KafkaTestConsumer out = KafkaTestConsumer.forTopics(broker, MessagingTestApplication.CORRELATION_OUT)) {
            KafkaTestProducer.send(broker, MessagingTestApplication.CORRELATION_IN, key, payload(), headers);
            await().atMost(KAFKA_TIMEOUT).until(() -> listeners.observedMdc.containsKey(messageId));
            ConsumerRecord<String, String> followUp = out.awaitRecord(key, KAFKA_TIMEOUT);
            List<String> propagated = KafkaTestConsumer.headerValues(followUp, "correlationId");
            assertThat(propagated).hasSize(1);
            return new Observed(listeners.observedMdc.get(messageId).get("correlationId"), propagated.getFirst());
        }
    }

    /** The correlation id an HTTP request with that X-Correlation-Id ends up with (in the message it produces). */
    private String httpCorrelationIdFor(String header) throws Exception {
        String key = UUID.randomUUID().toString();
        try (KafkaTestConsumer out = KafkaTestConsumer.forTopics(broker, MessagingTestApplication.HTTP_OUT)) {
            mockMvc.perform(post("/test/outbox/" + key).header("X-Correlation-Id", header)).andExpect(status().isOk());
            return KafkaTestConsumer.headerValues(out.awaitRecord(key, KAFKA_TIMEOUT), "correlationId").getFirst();
        }
    }

    private static boolean isUuid(String value) {
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    static Stream<String> clearlyUnsafeValues() {
        return Stream.of("abc\r\nFAKE LOG LINE level=ERROR", "tab\there", "nul\u0000byte", "x".repeat(1000), "", "   ");
    }

    // H-2: an invalid (unsafe) Kafka correlationId is replaced in the MDC, by a UUID, and the replacement propagates
    @ParameterizedTest(name = "[{index}]")
    @MethodSource("clearlyUnsafeValues")
    void invalidKafkaCorrelationId_isReplacedInTheMdc_andTheReplacementIsPropagated(String invalid) {
        Observed observed = consumeWithCorrelationId(invalid);
        assertThat(observed.inMdc()).isNotEqualTo(invalid);
        assertThat(isUuid(observed.inMdc())).as("replaced by a generated UUID: " + observed.inMdc()).isTrue();
        assertThat(observed.propagated()).isEqualTo(observed.inMdc());
    }

    // H-2 (+ D-09): a missing Kafka correlationId gets a generated UUID, propagated to the follow-up message
    @Test
    void missingKafkaCorrelationId_getsAGeneratedUuid_andItIsPropagated() {
        Observed first = consumeWithCorrelationId(null);
        Observed second = consumeWithCorrelationId(null);
        assertThat(isUuid(first.inMdc())).isTrue();
        assertThat(first.propagated()).isEqualTo(first.inMdc());
        assertThat(second.inMdc()).as("one per message, not a shared constant").isNotEqualTo(first.inMdc());
    }

    // H-2 (regression): a valid correlationId is kept as is
    @Test
    void validKafkaCorrelationId_isKept() {
        String valid = UUID.randomUUID().toString();
        Observed observed = consumeWithCorrelationId(valid);
        assertThat(observed.inMdc()).isEqualTo(valid);
        assertThat(observed.propagated()).isEqualTo(valid);
    }

    static Stream<String> valuesForConsistency() {
        return Stream.concat(clearlyUnsafeValues(), Stream.of(
                UUID.randomUUID().toString(), "order-42", "trace:abc.def_1", "a".repeat(64), "a".repeat(65),
                "has space", "<script>alert(1)</script>", "café", "x;y=z"));
    }

    // H-2: "validated like the HTTP one": the same value is accepted on Kafka iff it is accepted on HTTP
    @ParameterizedTest(name = "[{index}]")
    @MethodSource("valuesForConsistency")
    void kafkaAndHttp_acceptAndRejectTheSameValues(String value) throws Exception {
        boolean acceptedOnHttp = value.equals(httpCorrelationIdFor(value));
        boolean acceptedOnKafka = value.equals(consumeWithCorrelationId(value).inMdc());
        assertThat(acceptedOnKafka).as("accepted on Kafka == accepted on HTTP (HTTP accepted: " + acceptedOnHttp + ")")
                .isEqualTo(acceptedOnHttp);
    }
}
