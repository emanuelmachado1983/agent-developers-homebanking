package com.homebanking.messaging.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;

import com.homebanking.messaging.it.app.MessagingTestApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * D-16: every record sent to a {@code -dlt} topic is logged at ERROR by libs/messaging with {@code messageId},
 * {@code messageType}, {@code correlationId}, the original topic and the failure reason, and without the payload.
 * Covered for the three ways a listener gets retry/DLT settings: the global configuration (no annotation),
 * {@code @HomebankingRetryableTopic} and a plain {@code @RetryableTopic}.
 */
@ExtendWith(OutputCaptureExtension.class)
class DeadLetterLoggingIntegrationTest extends MessagingIntegrationTestSupport {

    private record Sent(String messageId, String correlationId, String messageType, String payloadMarker) {
    }

    private static String userRegistered(String marker) {
        return "{\"userId\":\"" + UUID.randomUUID() + "\",\"email\":\"" + marker + "@example.com\","
                + "\"fullName\":\"" + marker + "\",\"registeredAt\":\"2026-12-07T10:00:00Z\"}";
    }

    private Sent send(String topic, String messageType, String json) {
        String messageId = UUID.randomUUID().toString();
        String correlationId = UUID.randomUUID().toString();
        String marker = "PAYLOADMARKER" + UUID.randomUUID().toString().replace("-", "");
        String body = json.replace("%MARKER%", marker);
        String key = UUID.randomUUID().toString();
        try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, dltOf(topic))) {
            KafkaTestProducer.send(broker, topic, key, body == null ? null : EventsPayloads.bytes(body),
                    KafkaTestProducer.envelope(messageId, messageType, correlationId));
            dlt.awaitRecord(key, KAFKA_TIMEOUT);
        }
        return new Sent(messageId, correlationId, messageType, marker);
    }

    private static String dltOf(String topic) {
        return topic.equals(MessagingTestApplication.CUSTOM_RETRY) ? topic + "-custom-dlt" : topic + "-dlt";
    }

    private static List<String> errorLinesFor(CapturedOutput output, String messageId) {
        return output.getAll().lines().filter(l -> l.contains(" ERROR ") && l.contains(messageId)).toList();
    }

    /**
     * Exactly one ERROR line mentions the message (one per record sent to the DLT, not one per attempt), and it has
     * messageId, messageType, correlationId, the original (main) topic and the reason, and no payload.
     */
    private static void assertLoggedOnce(CapturedOutput output, Sent sent, String mainTopic, String reason) {
        await().atMost(Duration.ofSeconds(30)).until(() -> !errorLinesFor(output, sent.messageId()).isEmpty());
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(errorLinesFor(output, sent.messageId())).as("one ERROR line per DLT record").hasSize(1));
        String line = errorLinesFor(output, sent.messageId()).getFirst();
        assertThat(line).contains(sent.messageId(), sent.messageType(), sent.correlationId());
        // the main topic as a whole token (not only as the prefix of "<topic>-retry-1" or "<topic>-dlt")
        assertThat(line).as("original topic").containsPattern(Pattern.quote(mainTopic) + "(?![-\\w.])");
        assertThat(line).as("failure reason").containsPattern(reason);
        // H-9: logged right before the publish, so the line says the message is being sent to the DLT
        assertThat(line).contains("Sending message to DLT");
        assertThat(line).as("no payload").doesNotContain(sent.payloadMarker());
        assertThat(output.getAll()).as("the payload is not logged anywhere on the DLT path")
                .doesNotContain(sent.payloadMarker());
    }

    // D-16 – global configuration (no annotation): invalid payload (D-14 required field missing)
    @Test
    void globalConfig_invalidPayload_isLoggedOnceAtError(CapturedOutput output) {
        String topic = MessagingTestApplication.GLOBAL_AMOUNTS;
        String json = "{\"userId\":\"" + UUID.randomUUID() + "\",\"fullName\":\"%MARKER%\","
                + "\"registeredAt\":\"2026-12-07T10:00:00Z\"}";
        Sent sent = send(topic, "UserRegistered.v1", json);
        assertLoggedOnce(output, sent, topic, Pattern.quote("email"));
    }

    // D-16 – global configuration: InvalidMessageException thrown by the listener
    @Test
    void globalConfig_invalidMessageException_isLoggedOnceAtError(CapturedOutput output) {
        String topic = MessagingTestApplication.GLOBAL_INVALID;
        Sent sent = send(topic, "UserRegistered.v1", userRegistered("%MARKER%"));
        assertLoggedOnce(output, sent, topic, Pattern.quote("invalid message"));
    }

    // D-16 – global configuration: after 3 attempts, logged once (not per attempt), with the main topic as original
    @Test
    void globalConfig_afterRetriesExhausted_isLoggedOnceWithTheMainTopic(CapturedOutput output) {
        String topic = MessagingTestApplication.GLOBAL_FAILS;
        Sent sent = send(topic, "UserRegistered.v1", userRegistered("%MARKER%"));
        assertLoggedOnce(output, sent, topic, Pattern.quote("always fails"));
    }

    // D-16 – @HomebankingRetryableTopic: after retries
    @Test
    void homebankingRetryableTopic_afterRetriesExhausted_isLoggedOnceAtError(CapturedOutput output) {
        String topic = MessagingTestApplication.ALWAYS_FAILS;
        Sent sent = send(topic, "UserRegistered.v1", userRegistered("%MARKER%"));
        assertLoggedOnce(output, sent, topic, Pattern.quote("always fails"));
    }

    // D-16 – @HomebankingRetryableTopic: InvalidMessageException
    @Test
    void homebankingRetryableTopic_invalidMessageException_isLoggedOnceAtError(CapturedOutput output) {
        String topic = MessagingTestApplication.INVALID;
        Sent sent = send(topic, "UserRegistered.v1", userRegistered("%MARKER%"));
        assertLoggedOnce(output, sent, topic, Pattern.quote("invalid message"));
    }

    // D-16 – @HomebankingRetryableTopic: invalid amount (D-15) during deserialization
    @Test
    void homebankingRetryableTopic_invalidPayload_isLoggedOnceAtError(CapturedOutput output) {
        String topic = MessagingTestApplication.POISON;
        String json = EventsPayloads.with("DebitAccount.v1", "description", "\"%MARKER%\"")
                .replace("\"100.00\"", "\"100.005\"");
        Sent sent = send(topic, "DebitAccount.v1", json);
        assertLoggedOnce(output, sent, topic, Pattern.quote("amount"));
    }

    // D-16 – plain @RetryableTopic: InvalidMessageException
    @Test
    void plainRetryableTopic_invalidMessageException_isLoggedOnceAtError(CapturedOutput output) {
        String topic = MessagingTestApplication.INVALID_PLAIN;
        Sent sent = send(topic, "UserRegistered.v1", userRegistered("%MARKER%"));
        assertLoggedOnce(output, sent, topic, Pattern.quote("invalid message"));
    }

    // D-16 – plain @RetryableTopic: non-deserializable payload
    @Test
    void plainRetryableTopic_nonDeserializablePayload_isLoggedOnceAtError(CapturedOutput output) {
        String topic = MessagingTestApplication.INVALID_PLAIN;
        Sent sent = send(topic, "UserRegistered.v1", "{\"fullName\":\"%MARKER%\", not json");
        assertLoggedOnce(output, sent, topic, "(?i)(De)?Serializ");
    }

    // D-16 – plain @RetryableTopic with its own settings (2 attempts, "-custom-dlt"): after retries
    @Test
    void ownRetryableTopicSettings_afterRetriesExhausted_isLoggedOnceAtError(CapturedOutput output) {
        String topic = MessagingTestApplication.CUSTOM_RETRY;
        Sent sent = send(topic, "UserRegistered.v1", userRegistered("%MARKER%"));
        assertLoggedOnce(output, sent, topic, Pattern.quote("always fails"));
    }

    // D-16 + H-3: a tombstone sent to the DLT is logged too
    @Test
    void tombstone_isLoggedOnceAtError(CapturedOutput output) {
        String topic = MessagingTestApplication.GLOBAL_AMOUNTS;
        String messageId = UUID.randomUUID().toString();
        String correlationId = UUID.randomUUID().toString();
        String key = UUID.randomUUID().toString();
        try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, topic + "-dlt")) {
            KafkaTestProducer.send(broker, topic, key, (byte[]) null, Map.of("messageId", messageId,
                    "messageType", "UserRegistered.v1", "correlationId", correlationId));
            dlt.awaitRecord(key, KAFKA_TIMEOUT);
        }
        // no payload to leak; the reason names the tombstone (H-3)
        assertLoggedOnce(output, new Sent(messageId, correlationId, "UserRegistered.v1", "no-payload-" + messageId),
                topic, "(?i)tombstone");
    }
}
