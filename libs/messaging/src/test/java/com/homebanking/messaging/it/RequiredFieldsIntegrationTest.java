package com.homebanking.messaging.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import com.homebanking.testing.kafka.DeadLetterAssertions;

import com.homebanking.contracts.v1.CreditAccount;
import com.homebanking.contracts.v1.DebitAccount;
import com.homebanking.contracts.v1.LedgerEntryRecorded;
import com.homebanking.messaging.it.app.MessagingTestApplication;
import com.homebanking.messaging.it.app.TestListeners;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * D-14: every field of every v1 record is required except {@code requestedBy}, {@code reference} and
 * {@code description}. A payload with a required field null or missing is an invalid message: it never reaches the
 * listener, is not retried and lands in {@code <topic>-dlt}. Optional fields may be null or missing.
 */
class RequiredFieldsIntegrationTest extends MessagingIntegrationTestSupport {

    /** Listener without any retry annotation (global settings, D-13); records what it receives. */
    private static final String TOPIC = MessagingTestApplication.GLOBAL_AMOUNTS;

    @Autowired
    TestListeners listeners;

    static Stream<Arguments> requiredFields() {
        return EventsPayloads.MESSAGE_TYPES.stream()
                .flatMap(type -> EventsPayloads.requiredFields(type).stream().map(field -> Arguments.of(type, field)));
    }

    // D-14 (sanity: the field lists come from docs/EVENTS.md; 61 required fields in total)
    @Test
    void everyDocumentedFieldExceptTheThreeOptionalOnesIsCoveredAsRequired() {
        assertThat(requiredFields().count()).isEqualTo(61);
    }

    // D-14: required field null and required field missing -> DLT, no retries, listener never called
    @ParameterizedTest(name = "{0}.{1} null / missing")
    @MethodSource("requiredFields")
    void requiredFieldNullOrMissing_neverReachesListener_isNotRetried_andLandsInDlt(String type, String field) {
        assertStraightToDlt(TOPIC, type, EventsPayloads.with(type, field, "null"));
        assertStraightToDlt(TOPIC, type, EventsPayloads.with(type, field, null));
    }

    // D-14: the primitive boolean `compensated` missing is not silently read as false
    @Test
    void transferFailedWithoutCompensated_isInvalid_andLandsInDlt() {
        assertStraightToDlt(TOPIC, "TransferFailed.v1", EventsPayloads.with("TransferFailed.v1", "compensated", null));
    }

    // D-14 on a listener annotated with @HomebankingRetryableTopic
    @Test
    void requiredFieldMissing_onAnnotatedListener_landsInDltWithoutRetries() {
        assertStraightToDlt(MessagingTestApplication.POISON, "TransferFailed.v1",
                EventsPayloads.with("TransferFailed.v1", "compensated", null));
        assertStraightToDlt(MessagingTestApplication.POISON, "DebitAccount.v1",
                EventsPayloads.with("DebitAccount.v1", "operationId", "null"));
    }

    // D-14 on a listener with a plain @RetryableTopic (its method records an attempt before throwing)
    @Test
    void requiredFieldMissing_onPlainRetryableTopicListener_landsInDltWithoutReachingIt() {
        assertStraightToDlt(MessagingTestApplication.INVALID_PLAIN, "UserRegistered.v1",
                EventsPayloads.with("UserRegistered.v1", "email", null));
    }

    // D-14: an empty JSON object misses every required field
    @Test
    void emptyObjectPayload_landsInDlt() {
        assertStraightToDlt(TOPIC, "AccountOpened.v1", "{}");
    }

    static Stream<Arguments> optionalFields() {
        return EventsPayloads.MESSAGE_TYPES.stream()
                .flatMap(type -> EventsPayloads.optionalFields(type).stream().map(field -> Arguments.of(type, field)));
    }

    // D-14 (sanity: requestedBy in DebitAccount; description in DebitAccount, CreditAccount, LedgerEntryRecorded;
    // reference in LedgerEntryRecorded)
    @Test
    void optionalFieldsAreExactlyTheDocumentedOnes() {
        assertThat(optionalFields().map(a -> a.get()[0] + "." + a.get()[1]).toList()).containsExactlyInAnyOrder(
                "DebitAccount.v1.requestedBy", "DebitAccount.v1.description", "CreditAccount.v1.description",
                "LedgerEntryRecorded.v1.description", "LedgerEntryRecorded.v1.reference");
    }

    // D-14: optional fields (requestedBy, reference, description) may be null or missing: processed normally
    @ParameterizedTest(name = "{0}.{1} null / missing")
    @MethodSource("optionalFields")
    void optionalFieldNullOrMissing_isProcessedNormally(String type, String field) {
        for (String token : new String[]{"null", null}) {
            Object value = assertProcessed(type, EventsPayloads.with(type, field, token));
            assertThat(optionalValue(value, field)).as(type + "." + field).isNull();
        }
    }

    // D-14: every optional field of a record absent at once
    @Test
    void allOptionalFieldsMissingAtOnce_isProcessedNormally() {
        for (String type : List.of("DebitAccount.v1", "CreditAccount.v1", "LedgerEntryRecorded.v1")) {
            LinkedHashMap<String, String> fields = EventsPayloads.valid(type);
            EventsPayloads.OPTIONAL_FIELDS.forEach(fields::remove);
            Object value = assertProcessed(type, EventsPayloads.render(fields));
            for (String field : EventsPayloads.optionalFields(type)) {
                assertThat(optionalValue(value, field)).as(type + "." + field).isNull();
            }
        }
    }

    // D-14: a complete payload of every message type is processed normally
    @ParameterizedTest(name = "{0}")
    @MethodSource("messageTypes")
    void completePayload_isProcessedNormally(String type) {
        assertProcessed(type, EventsPayloads.render(EventsPayloads.valid(type)));
    }

    static Stream<String> messageTypes() {
        return EventsPayloads.MESSAGE_TYPES.stream();
    }

    private Object assertProcessed(String type, String json) {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        KafkaTestProducer.send(broker, TOPIC, key, EventsPayloads.bytes(json),
                KafkaTestProducer.envelope(messageId, type, UUID.randomUUID().toString()));
        await().atMost(KAFKA_TIMEOUT).until(() -> listeners.received.containsKey(messageId));
        Object value = listeners.received.get(messageId);
        assertThat(value).isNotSameAs(TestListeners.NULL_VALUE);
        assertThat(listeners.attempts.get(messageId)).hasSize(1);
        return value;
    }

    private static Object optionalValue(Object value, String field) {
        return switch (value) {
            case DebitAccount m when field.equals("requestedBy") -> m.requestedBy();
            case DebitAccount m when field.equals("description") -> m.description();
            case CreditAccount m when field.equals("description") -> m.description();
            case LedgerEntryRecorded m when field.equals("description") -> m.description();
            case LedgerEntryRecorded m when field.equals("reference") -> m.reference();
            default -> throw new AssertionError("unexpected " + field + " in " + value);
        };
    }

    private void assertStraightToDlt(String topic, String type, String json) {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, topic + "-dlt")) {
            KafkaTestProducer.send(broker, topic, key, EventsPayloads.bytes(json),
                    KafkaTestProducer.envelope(messageId, type, UUID.randomUUID().toString()));

            ConsumerRecord<String, String> dead = dlt.awaitRecord(key, KAFKA_TIMEOUT);
            assertThat(dead.value()).as("original payload kept").isEqualTo(json);
            assertThat(KafkaTestConsumer.headerValues(dead, "messageId")).contains(messageId);
            DeadLetterAssertions.assertReachedDltWithoutRetries(broker, topic, key, dead);
        }
        assertThat(listeners.attempts.get(messageId)).as("listener never invoked").isNull();
        assertThat(listeners.received.get(messageId)).isNull();
    }
}
