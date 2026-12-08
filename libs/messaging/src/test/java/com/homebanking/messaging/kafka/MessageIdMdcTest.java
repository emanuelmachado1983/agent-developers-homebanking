package com.homebanking.messaging.kafka;

import com.homebanking.messaging.InvalidMessageException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * H-6: the raw value of a {@code messageId} that is not a UUID never reaches the MDC ({@code messageId} /
 * {@code causationId}), so it can never become the {@code causationId} of a produced message (D-03, D-05). This holds
 * on a main topic (where the record is rejected) and on a {@code -dlt} topic (where it is let through to a DLT
 * listener), and a previous record's ids never leak into the next one.
 */
class MessageIdMdcTest {

    private final CorrelationRecordInterceptor interceptor = new CorrelationRecordInterceptor();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    static Stream<String> invalidMessageIds() {
        return Stream.of("", " ", "not-a-uuid", "1-1-1-1-1", UUID.randomUUID().toString().replace("-", ""),
                "{" + UUID.randomUUID() + "}", UUID.randomUUID() + " ", UUID.randomUUID() + "\r\nINJECTED",
                "x".repeat(101), "g" + UUID.randomUUID().toString().substring(1));
    }

    private static ConsumerRecord<Object, Object> record(String topic, String messageId, Object value) {
        ConsumerRecord<Object, Object> record = new ConsumerRecord<>(topic, 0, 0L, "key", value);
        if (messageId != null) {
            record.headers().add(new RecordHeader("messageId", messageId.getBytes(StandardCharsets.UTF_8)));
        }
        record.headers().add(new RecordHeader("messageType", "UserRegistered.v1".getBytes(StandardCharsets.UTF_8)));
        record.headers().add(new RecordHeader("correlationId",
                UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8)));
        return record;
    }

    // H-6: on a main topic the record is rejected as invalid and the raw value is not in the MDC
    @ParameterizedTest(name = "[{index}] ''{0}''")
    @MethodSource("invalidMessageIds")
    void nonUuidMessageId_onMainTopic_isRejected_andNeverInTheMdc(String messageId) {
        assertThatThrownBy(() -> interceptor.intercept(record("orders.events", messageId, "{}"), null))
                .isInstanceOf(InvalidMessageException.class);
        assertThat(MDC.get("messageId")).isNull();
        assertThat(MDC.get("causationId")).isNull();
    }

    // H-6: on a DLT topic the record reaches a DLT listener, but the raw value is still not in the MDC
    @ParameterizedTest(name = "[{index}] ''{0}''")
    @MethodSource("invalidMessageIds")
    void nonUuidMessageId_onDltTopic_isNeverInTheMdc(String messageId) {
        interceptor.intercept(record("orders.events-dlt", messageId, "{}"), null);
        assertThat(MDC.get("messageId")).isNull();
        assertThat(MDC.get("causationId")).isNull();
    }

    // H-6: a missing messageId is rejected
    @Test
    void missingMessageId_onMainTopic_isRejected() {
        assertThatThrownBy(() -> interceptor.intercept(record("orders.events", null, "{}"), null))
                .isInstanceOf(InvalidMessageException.class);
        assertThat(MDC.get("causationId")).isNull();
    }

    // H-6: the previous record's (valid) ids never stay in the MDC for a following invalid record
    @Test
    void previousValidMessageId_doesNotLeakIntoTheNextInvalidRecord() {
        String valid = UUID.randomUUID().toString();
        interceptor.intercept(record("orders.events", valid, "{}"), null);
        assertThat(MDC.get("causationId")).isEqualTo(valid);

        assertThatThrownBy(() -> interceptor.intercept(record("orders.events", "1-1-1-1-1", "{}"), null))
                .isInstanceOf(InvalidMessageException.class);
        assertThat(MDC.get("messageId")).isNull();
        assertThat(MDC.get("causationId")).isNull();

        interceptor.intercept(record("orders.events", valid, "{}"), null);
        interceptor.intercept(record("orders.events-dlt", "not-a-uuid", "{}"), null);
        assertThat(MDC.get("causationId")).isNull();
    }

    // H-6: a valid UUID (as produced by OutboxWriter) is set as messageId and causationId
    @Test
    void uuidMessageId_isSetAsMessageIdAndCausationId() {
        String messageId = UUID.randomUUID().toString();
        ConsumerRecord<Object, Object> record = record("orders.events", messageId, "{}");
        assertThat(interceptor.intercept(record, null)).isSameAs(record);
        assertThat(MDC.get("messageId")).isEqualTo(messageId);
        assertThat(MDC.get("causationId")).isEqualTo(messageId);
    }
}
