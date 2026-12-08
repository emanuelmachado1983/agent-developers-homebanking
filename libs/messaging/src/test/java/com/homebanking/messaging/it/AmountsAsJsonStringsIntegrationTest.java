package com.homebanking.messaging.it;

import com.homebanking.contracts.v1.AccountCredited;
import com.homebanking.contracts.v1.AccountDebited;
import com.homebanking.contracts.v1.CreditAccount;
import com.homebanking.contracts.v1.DebitAccount;
import com.homebanking.contracts.v1.LedgerEntryRecorded;
import com.homebanking.contracts.v1.TransferCompleted;
import com.homebanking.contracts.v1.TransferFailed;
import com.homebanking.messaging.it.app.MessagingTestApplication;
import com.homebanking.messaging.it.app.TestListeners;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * D-12: amounts in Kafka payloads must be JSON strings. A JSON number (decimal or integer) in {@code amount} or
 * {@code balanceAfter} is an invalid message: it never reaches the listener, is not retried and lands in
 * {@code <topic>-dlt}. The same payload with string amounts is processed normally.
 */
class AmountsAsJsonStringsIntegrationTest extends MessagingIntegrationTestSupport {

    private static final String TOPIC = MessagingTestApplication.GLOBAL_AMOUNTS;

    /** Message types whose payload has amounts; the ones with balanceAfter are flagged. */
    private static final Map<String, Boolean> TYPES_WITH_AMOUNTS = Map.of(
            "DebitAccount.v1", false,
            "CreditAccount.v1", false,
            "AccountDebited.v1", true,
            "AccountCredited.v1", true,
            "LedgerEntryRecorded.v1", true,
            "TransferCompleted.v1", false,
            "TransferFailed.v1", false);

    @Autowired
    TestListeners listeners;

    /**
     * JSON payload of {@code messageType} as another service would send it (field names from docs/EVENTS.md).
     * {@code amount} / {@code balanceAfter} are raw JSON tokens ({@code "\"100.00\""}, {@code "100.00"}, ...);
     * a {@code null} token omits the field.
     */
    static String payload(String messageType, String amount, String balanceAfter) {
        String op = "\"operationId\":\"" + UUID.randomUUID() + "\",\"sagaId\":\"" + UUID.randomUUID() + "\"";
        List<String> fields = new ArrayList<>();
        switch (messageType) {
            case "DebitAccount.v1" -> {
                fields.add(op);
                fields.add("\"accountNumber\":\"0000000001\"");
                fields.add("\"requestedBy\":\"" + UUID.randomUUID() + "\"");
                add(fields, "amount", amount);
                fields.add("\"currency\":\"ARS\",\"entryType\":\"TRANSFER_OUT\",\"description\":\"Rent\"");
            }
            case "CreditAccount.v1" -> {
                fields.add(op);
                fields.add("\"accountNumber\":\"0000000002\"");
                add(fields, "amount", amount);
                fields.add("\"currency\":\"ARS\",\"entryType\":\"TRANSFER_IN\",\"description\":\"Rent\"");
            }
            case "AccountDebited.v1", "AccountCredited.v1" -> {
                fields.add(op);
                fields.add("\"accountNumber\":\"0000000001\"");
                add(fields, "amount", amount);
                add(fields, "balanceAfter", balanceAfter);
            }
            case "LedgerEntryRecorded.v1" -> {
                fields.add("\"entryId\":\"" + UUID.randomUUID() + "\",\"accountNumber\":\"0000000001\"");
                fields.add("\"ownerId\":\"" + UUID.randomUUID() + "\",\"entryType\":\"DEPOSIT\"");
                add(fields, "amount", amount);
                fields.add("\"currency\":\"ARS\"");
                add(fields, "balanceAfter", balanceAfter);
                fields.add("\"description\":\"Cash\",\"reference\":null,\"recordedAt\":\"2026-12-07T10:00:00Z\"");
            }
            case "TransferCompleted.v1" -> {
                fields.add("\"transferId\":\"" + UUID.randomUUID() + "\"");
                fields.add("\"sourceAccountNumber\":\"0000000001\",\"destinationAccountNumber\":\"0000000002\"");
                add(fields, "amount", amount);
                fields.add("\"currency\":\"ARS\",\"completedAt\":\"2026-12-07T10:00:00Z\"");
            }
            case "TransferFailed.v1" -> {
                fields.add("\"transferId\":\"" + UUID.randomUUID() + "\"");
                fields.add("\"sourceAccountNumber\":\"0000000001\",\"destinationAccountNumber\":\"0000000002\"");
                add(fields, "amount", amount);
                fields.add("\"currency\":\"ARS\",\"reason\":\"INSUFFICIENT_FUNDS\",\"compensated\":false");
                fields.add("\"failedAt\":\"2026-12-07T10:00:00Z\"");
            }
            default -> throw new IllegalArgumentException(messageType);
        }
        return "{" + String.join(",", fields) + "}";
    }

    private static void add(List<String> fields, String name, String token) {
        if (token != null) {
            fields.add("\"" + name + "\":" + token);
        }
    }

    static Stream<Arguments> numericAmounts() {
        List<Arguments> cases = new ArrayList<>();
        for (Map.Entry<String, Boolean> type : TYPES_WITH_AMOUNTS.entrySet()) {
            String validBalance = type.getValue() ? "\"250.50\"" : null;
            cases.add(Arguments.of(type.getKey(), "100.00", validBalance));
            cases.add(Arguments.of(type.getKey(), "100", validBalance));
            if (type.getValue()) {
                cases.add(Arguments.of(type.getKey(), "\"100.00\"", "250.50"));
                cases.add(Arguments.of(type.getKey(), "\"100.00\"", "250"));
            }
        }
        return cases.stream();
    }

    // D-12
    @ParameterizedTest(name = "{0} amount={1} balanceAfter={2}")
    @MethodSource("numericAmounts")
    void amountAsJsonNumber_neverReachesListener_isNotRetried_andLandsInDlt(String type, String amount, String balance) {
        assertStraightToDlt(TOPIC, type, payload(type, amount, balance));
    }

    // D-12 (same treatment on a listener annotated with @HomebankingRetryableTopic)
    @Test
    void amountAsJsonNumber_onAnnotatedListener_landsInDltWithoutRetries() {
        assertStraightToDlt(MessagingTestApplication.POISON, "DebitAccount.v1",
                payload("DebitAccount.v1", "100.00", null));
    }

    // D-12 (the same messages with string amounts are processed normally)
    @ParameterizedTest(name = "{0}")
    @MethodSource("typesWithAmounts")
    void amountAsJsonString_isProcessedNormally(String type) {
        boolean hasBalance = TYPES_WITH_AMOUNTS.get(type);
        String messageId = UUID.randomUUID().toString();
        String key = UUID.randomUUID().toString();
        try (KafkaProbe dlt = KafkaProbe.consume(broker, TOPIC + "-dlt")) {
            KafkaProbe.send(broker, TOPIC, key,
                    payload(type, "\"100.00\"", hasBalance ? "\"250.50\"" : null).getBytes(StandardCharsets.UTF_8),
                    KafkaProbe.envelope(messageId, type, UUID.randomUUID().toString()));

            await().atMost(KAFKA_TIMEOUT).until(() -> listeners.received.containsKey(messageId));
            assertThat(dlt.withKey(key)).isEmpty();
        }

        Object value = listeners.received.get(messageId);
        assertThat(amountOf(value)).isEqualByComparingTo("100.00");
        assertThat(amountOf(value).scale()).isEqualTo(2);
        if (hasBalance) {
            assertThat(balanceAfterOf(value)).isEqualByComparingTo("250.50");
        }
        assertThat(listeners.attempts.get(messageId)).hasSize(1);
    }

    // D-12 (only JSON strings are amounts: booleans, objects and arrays are invalid too) + AC-000-08 (a string that
    // is not a number cannot be deserialized)
    @ParameterizedTest(name = "amount={0}")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"true", "{}", "[]", "\"abc\""})
    void amountThatIsNotANumericString_landsInDltWithoutRetries(String token) {
        assertStraightToDlt(TOPIC, "DebitAccount.v1", payload("DebitAccount.v1", token, null));
    }

    // D-12 + CONVENTIONS "Money": a string amount with 3 decimals never reaches a listener rounded
    @Test
    void stringAmountWithThreeDecimals_neverReachesListenerRounded() {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        try (KafkaProbe dlt = KafkaProbe.consume(broker, TOPIC + "-dlt")) {
            KafkaProbe.send(broker, TOPIC, key,
                    payload("DebitAccount.v1", "\"100.005\"", null).getBytes(StandardCharsets.UTF_8),
                    KafkaProbe.envelope(messageId, "DebitAccount.v1", UUID.randomUUID().toString()));
            await().atMost(KAFKA_TIMEOUT).until(() -> !dlt.withKey(key).isEmpty()
                    || listeners.received.containsKey(messageId));
        }
        Object value = listeners.received.get(messageId);
        if (value != null) {
            assertThat(amountOf(value)).as("never rounded silently").isEqualByComparingTo("100.005");
        }
    }

    static Stream<String> typesWithAmounts() {
        return TYPES_WITH_AMOUNTS.keySet().stream().sorted();
    }

    private void assertStraightToDlt(String topic, String type, String json) {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        byte[] value = json.getBytes(StandardCharsets.UTF_8);
        try (KafkaProbe dlt = KafkaProbe.consume(broker, topic + "-dlt");
             KafkaProbe retry = KafkaProbe.consume(broker, topic + "-retry-0", topic + "-retry-1")) {
            KafkaProbe.send(broker, topic, key, value,
                    KafkaProbe.envelope(messageId, type, UUID.randomUUID().toString()));

            await().atMost(KAFKA_TIMEOUT).until(() -> !dlt.withKey(key).isEmpty());
            ConsumerRecord<String, String> dead = dlt.withKey(key).getFirst();
            assertThat(dead.value()).as("original payload kept").isEqualTo(json);
            assertThat(KafkaProbe.headerValues(dead, "messageId")).contains(messageId);
            assertThat(retry.withKey(key)).as("never sent to a retry topic").isEmpty();
        }
        assertThat(listeners.attempts.get(messageId)).as("listener never invoked").isNull();
        assertThat(listeners.received.get(messageId)).isNull();
    }

    static BigDecimal amountOf(Object value) {
        return switch (value) {
            case DebitAccount m -> m.amount();
            case CreditAccount m -> m.amount();
            case AccountDebited m -> m.amount();
            case AccountCredited m -> m.amount();
            case LedgerEntryRecorded m -> m.amount();
            case TransferCompleted m -> m.amount();
            case TransferFailed m -> m.amount();
            default -> throw new AssertionError("unexpected payload " + value);
        };
    }

    static BigDecimal balanceAfterOf(Object value) {
        return switch (value) {
            case AccountDebited m -> m.balanceAfter();
            case AccountCredited m -> m.balanceAfter();
            case LedgerEntryRecorded m -> m.balanceAfter();
            default -> throw new AssertionError("no balanceAfter in " + value);
        };
    }
}
