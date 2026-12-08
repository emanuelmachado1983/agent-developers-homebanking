package com.homebanking.testing.kafka;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.condition.EmbeddedKafkaCondition;
import org.springframework.kafka.test.context.EmbeddedKafka;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * H-8: the shared Kafka test helpers do what services rely on: raw sends (exact bytes, tombstones, exact headers),
 * draining to the end offsets, and "reached the DLT without retries" that really fails when a retry happened (and is
 * never vacuous).
 */
@EmbeddedKafka(partitions = 3,
        topics = {KafkaTestHelpersTest.MAIN, KafkaTestHelpersTest.MAIN + "-retry-0", KafkaTestHelpersTest.MAIN + "-retry-1",
                KafkaTestHelpersTest.MAIN + "-dlt", KafkaTestHelpersTest.NO_RETRY, KafkaTestHelpersTest.NO_RETRY + "-dlt",
                KafkaTestHelpersTest.DRAIN, KafkaTestHelpersTest.RAW},
        brokerProperties = {"group.initial.rebalance.delay.ms=0", "offsets.topic.num.partitions=1"})
class KafkaTestHelpersTest {

    static final String MAIN = "helpers.main";
    static final String NO_RETRY = "helpers.no-retry";
    static final String DRAIN = "helpers.drain";
    static final String RAW = "helpers.raw";
    private static final Duration TIMEOUT = Duration.ofSeconds(60);

    private static EmbeddedKafkaBroker broker() {
        return EmbeddedKafkaCondition.getBroker();
    }

    private static Map<String, String> dltHeaders(String originalTopic) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("messageId", UUID.randomUUID().toString());
        if (originalTopic != null) {
            headers.put(DeadLetterAssertions.ORIGINAL_TOPIC_HEADER, originalTopic);
        }
        return headers;
    }

    private static ConsumerRecord<String, String> sendToDltAndRead(String dltTopic, String key, Map<String, String> headers) {
        try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker(), dltTopic)) {
            KafkaTestProducer.send(broker(), dltTopic, key, "{}", headers);
            return dlt.awaitRecord(key, TIMEOUT);
        }
    }

    // H-8: passes when the record failed on the main topic and no retry topic has its key
    @Test
    void assertReachedDltWithoutRetries_passes_whenNoRetryHadTheKey() {
        String key = UUID.randomUUID().toString();
        // another key on a retry topic must not matter
        KafkaTestProducer.send(broker(), MAIN + "-retry-0", UUID.randomUUID().toString(), "{}", Map.of());
        ConsumerRecord<String, String> dead = sendToDltAndRead(MAIN + "-dlt", key, dltHeaders(MAIN));

        assertThatCode(() -> DeadLetterAssertions.assertReachedDltWithoutRetries(broker(), MAIN, key, dead))
                .doesNotThrowAnyException();
    }

    // H-8: fails when a retry happened (a record with that key on any retry topic)
    @Test
    void assertReachedDltWithoutRetries_fails_whenARetryHappened() {
        for (String retryTopic : List.of(MAIN + "-retry-0", MAIN + "-retry-1")) {
            String key = UUID.randomUUID().toString();
            KafkaTestProducer.send(broker(), retryTopic, key, "{}", dltHeaders(MAIN));
            ConsumerRecord<String, String> dead = sendToDltAndRead(MAIN + "-dlt", key, dltHeaders(MAIN));

            assertThatThrownBy(() -> DeadLetterAssertions.assertReachedDltWithoutRetries(broker(), MAIN, key, dead))
                    .as("retry on %s", retryTopic)
                    .isInstanceOf(AssertionError.class);
        }
    }

    // H-8: fails when the DLT record did not fail on the main topic (wrong or missing original-topic header)
    @Test
    void assertReachedDltWithoutRetries_fails_whenOriginalTopicIsNotTheMainTopic() {
        String wrongKey = UUID.randomUUID().toString();
        ConsumerRecord<String, String> wrong = sendToDltAndRead(MAIN + "-dlt", wrongKey, dltHeaders(MAIN + "-retry-1"));
        assertThatThrownBy(() -> DeadLetterAssertions.assertReachedDltWithoutRetries(broker(), MAIN, wrongKey, wrong))
                .isInstanceOf(AssertionError.class);

        String missingKey = UUID.randomUUID().toString();
        ConsumerRecord<String, String> missing = sendToDltAndRead(MAIN + "-dlt", missingKey, dltHeaders(null));
        assertThatThrownBy(() -> DeadLetterAssertions.assertReachedDltWithoutRetries(broker(), MAIN, missingKey, missing))
                .isInstanceOf(AssertionError.class);
    }

    // H-8: never vacuous: fails when the main topic has no retry topics at all
    @Test
    void assertReachedDltWithoutRetries_fails_whenNoRetryTopicsExist() {
        String key = UUID.randomUUID().toString();
        ConsumerRecord<String, String> dead = sendToDltAndRead(NO_RETRY + "-dlt", key, dltHeaders(NO_RETRY));
        assertThatThrownBy(() -> DeadLetterAssertions.assertReachedDltWithoutRetries(broker(), NO_RETRY, key, dead))
                .isInstanceOf(AssertionError.class);
    }

    // H-8: the retry topics of a main topic are found, and only those
    @Test
    void retryTopicsOf_findsOnlyTheRetryTopicsOfThatTopic() {
        assertThat(DeadLetterAssertions.retryTopicsOf(broker(), MAIN))
                .containsExactly(MAIN + "-retry-0", MAIN + "-retry-1");
        assertThat(DeadLetterAssertions.retryTopicsOf(broker(), NO_RETRY)).isEmpty();
    }

    // H-8: drainToEnd reads every partition up to the end offsets (an absence assertion on it is reliable)
    @Test
    void drainToEnd_readsEveryRecordWrittenBefore() {
        int count = 60;
        String run = UUID.randomUUID().toString();
        for (int i = 0; i < count; i++) {
            KafkaTestProducer.send(broker(), DRAIN, run + "-" + i, "{\"i\":" + i + "}", Map.of());
        }
        try (KafkaTestConsumer consumer = KafkaTestConsumer.forTopics(broker(), DRAIN)) {
            List<ConsumerRecord<String, String>> records = consumer.drainToEnd();
            assertThat(records.stream().filter(r -> r.key().startsWith(run))).hasSize(count);
            assertThat(records.stream().map(ConsumerRecord::partition).distinct()).as("several partitions").hasSizeGreaterThan(1);
        }
    }

    // H-8: awaitRecord fails (does not hang) when no record with that key arrives
    @Test
    void awaitRecord_failsWhenTheKeyNeverArrives() {
        try (KafkaTestConsumer consumer = KafkaTestConsumer.forTopics(broker(), RAW)) {
            assertThatThrownBy(() -> consumer.awaitRecord("never-" + UUID.randomUUID(), Duration.ofSeconds(2)))
                    .isInstanceOf(AssertionError.class);
        }
    }

    // H-8: raw sends: exact bytes, exact headers (order, duplicates are not needed), tombstones and null header values
    @Test
    void send_deliversExactBytesHeadersAndTombstones() {
        String key = UUID.randomUUID().toString();
        String tombstoneKey = UUID.randomUUID().toString();
        String json = "{\"amount\":100.005, \"x\":\"\\u00e9\"}";
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("messageId", "not-a-uuid\r\n");
        headers.put("empty", "");
        headers.put("nullValue", null);
        try (KafkaTestConsumer consumer = KafkaTestConsumer.forTopics(broker(), RAW)) {
            KafkaTestProducer.send(broker(), RAW, key, json, headers);
            KafkaTestProducer.send(broker(), RAW, tombstoneKey, (byte[]) null, Map.of("messageId", "t"));

            ConsumerRecord<String, String> record = consumer.awaitRecord(key, TIMEOUT);
            assertThat(record.value()).isEqualTo(json);
            assertThat(KafkaTestConsumer.headers(record)).isEqualTo(headers);
            assertThat(KafkaTestConsumer.headers(record).keySet()).containsExactly("messageId", "empty", "nullValue");
            assertThat(record.headers().lastHeader("nullValue").value()).isNull();
            assertThat(KafkaTestConsumer.headerValues(record, "nullValue")).as("null values skipped").isEmpty();

            ConsumerRecord<String, String> tombstone = consumer.awaitRecord(tombstoneKey, TIMEOUT);
            assertThat(tombstone.value()).isNull();
        }
        byte[] bytes = new byte[]{(byte) 0xC3, (byte) 0x28, 0x00};
        String bytesKey = UUID.randomUUID().toString();
        try (KafkaTestConsumer consumer = KafkaTestConsumer.forTopics(broker(), RAW)) {
            KafkaTestProducer.send(broker(), RAW, bytesKey, bytes, Map.of());
            ConsumerRecord<String, String> record = consumer.awaitRecord(bytesKey, TIMEOUT);
            assertThat(record.serializedValueSize()).isEqualTo(bytes.length);
        }
    }

    // H-8: envelopes have every EVENTS.md header; commands add replyTo; the map can be changed by a test
    @Test
    void envelopes_haveEveryEnvelopeHeader_andAreMutable() {
        String messageId = UUID.randomUUID().toString();
        Map<String, String> event = KafkaTestProducer.envelope(messageId, "UserRegistered.v1", "corr-1");
        assertThat(event).containsOnlyKeys("messageId", "messageType", "correlationId", "causationId", "occurredAt");
        assertThat(event).containsEntry("messageId", messageId).containsEntry("messageType", "UserRegistered.v1")
                .containsEntry("correlationId", "corr-1");
        assertThat(UUID.fromString(event.get("causationId"))).isNotNull();
        assertThat(Instant.parse(event.get("occurredAt"))).isNotNull();
        event.remove("messageId");
        assertThat(event).doesNotContainKey("messageId");

        Map<String, String> command = KafkaTestProducer.commandEnvelope(messageId, "DebitAccount.v1", "corr-2",
                "transfers.replies");
        assertThat(command).containsEntry("replyTo", "transfers.replies")
                .containsKeys("messageId", "messageType", "correlationId", "causationId", "occurredAt");
    }
}
