package com.homebanking.messaging.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import com.homebanking.testing.kafka.DeadLetterAssertions;

import com.homebanking.messaging.it.app.MessagingTestApplication;
import com.homebanking.messaging.it.app.TestListeners;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * D-15: an amount in a Kafka payload must be a JSON string matching exactly {@code ^\d+\.\d{2}$}. Anything else is an
 * invalid message: straight to {@code <topic>-dlt} (no retries, listener never called). Business limits (&gt; 0,
 * maximum) are not the library's job, so {@code "0.00"} and very large amounts in the right format are accepted.
 */
class StrictAmountFormatIntegrationTest extends MessagingIntegrationTestSupport {

    private static final String TOPIC = MessagingTestApplication.GLOBAL_AMOUNTS;

    /** Amount positions: {messageType, field}. Both `amount` and `balanceAfter` are covered. */
    private static final List<String[]> POSITIONS = List.of(
            new String[]{"DebitAccount.v1", "amount"},
            new String[]{"AccountDebited.v1", "amount"},
            new String[]{"AccountDebited.v1", "balanceAfter"},
            new String[]{"AccountCredited.v1", "balanceAfter"},
            new String[]{"LedgerEntryRecorded.v1", "balanceAfter"});

    /** The invalid examples listed in D-15, verbatim. */
    private static final List<String> SPEC_INVALID_EXAMPLES =
            List.of("", "  ", "100", "1e2", " 100.00 ", "100.005", "-5.00");

    /** More texts that do not match ^\d+\.\d{2}$ (sign, 1 decimal, no integer part, separators, newline, ...). */
    private static final List<String> OTHER_INVALID =
            List.of("+5.00", "100.0", ".50", "100.", "1,000.00", "100,00", "100.00\n", "1.5e1", "NaN", "0x10.00");

    @Autowired
    TestListeners listeners;

    static Stream<Arguments> specInvalidExamples() {
        List<Arguments> cases = new ArrayList<>();
        for (String[] position : POSITIONS) {
            for (String text : SPEC_INVALID_EXAMPLES) {
                cases.add(Arguments.of(position[0], position[1], text));
            }
        }
        return cases.stream();
    }

    // D-15: each example of the spec, in `amount` and in `balanceAfter`
    @ParameterizedTest(name = "{0}.{1} = \"{2}\"")
    @MethodSource("specInvalidExamples")
    void amountNotMatchingTheFormat_neverReachesListener_isNotRetried_andLandsInDlt(String type, String field,
                                                                                   String text) {
        assertStraightToDlt(type, EventsPayloads.with(type, field, EventsPayloads.str(text)));
    }

    static Stream<Arguments> otherInvalid() {
        List<Arguments> cases = new ArrayList<>();
        for (String text : OTHER_INVALID) {
            cases.add(Arguments.of("DebitAccount.v1", "amount", text));
            cases.add(Arguments.of("AccountDebited.v1", "balanceAfter", text));
        }
        return cases.stream();
    }

    // D-15: "anything else" is invalid
    @ParameterizedTest(name = "{0}.{1} = \"{2}\"")
    @MethodSource("otherInvalid")
    void otherTextsNotMatchingTheFormat_landInDlt(String type, String field, String text) {
        assertStraightToDlt(type, EventsPayloads.with(type, field, EventsPayloads.str(text)));
    }

    static Stream<Arguments> validAmounts() {
        List<Arguments> cases = new ArrayList<>();
        for (String[] position : POSITIONS) {
            for (String text : List.of("100.00", "0.50", "0.00")) {
                cases.add(Arguments.of(position[0], position[1], text));
            }
        }
        return cases.stream();
    }

    // D-15: "100.00", "0.50" (spec examples) and "0.00" (business limits stay in Money) are accepted, exactly
    @ParameterizedTest(name = "{0}.{1} = \"{2}\"")
    @MethodSource("validAmounts")
    void amountMatchingTheFormat_isProcessedNormally(String type, String field, String text) {
        Object value = assertProcessed(type, EventsPayloads.with(type, field, EventsPayloads.str(text)));
        BigDecimal read = field.equals("amount")
                ? AmountsAsJsonStringsIntegrationTest.amountOf(value)
                : AmountsAsJsonStringsIntegrationTest.balanceAfterOf(value);
        assertThat(read).isEqualByComparingTo(text);
        assertThat(read.scale()).isEqualTo(2);
    }

    // D-15: the maximum is a business limit (Money), not a format rule
    @Test
    void amountAboveTheBusinessMaximumButWellFormatted_isAcceptedByTheLibrary() {
        Object value = assertProcessed("DebitAccount.v1",
                EventsPayloads.with("DebitAccount.v1", "amount", EventsPayloads.str("1000000000.00")));
        assertThat(AmountsAsJsonStringsIntegrationTest.amountOf(value)).isEqualByComparingTo("1000000000.00");
    }

    // D-15 (+ D-12): a JSON number with exactly 2 decimals is still invalid (amounts are strings)
    @Test
    void amountAsJsonNumberWithTwoDecimals_landsInDlt() {
        assertStraightToDlt("AccountDebited.v1", EventsPayloads.with("AccountDebited.v1", "balanceAfter", "250.50"));
    }

    private Object assertProcessed(String type, String json) {
        String messageId = UUID.randomUUID().toString();
        KafkaTestProducer.send(broker, TOPIC, UUID.randomUUID().toString(), EventsPayloads.bytes(json),
                KafkaTestProducer.envelope(messageId, type, UUID.randomUUID().toString()));
        await().atMost(KAFKA_TIMEOUT).until(() -> listeners.received.containsKey(messageId));
        assertThat(listeners.attempts.get(messageId)).hasSize(1);
        return listeners.received.get(messageId);
    }

    private void assertStraightToDlt(String type, String json) {
        String key = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, TOPIC + "-dlt")) {
            KafkaTestProducer.send(broker, TOPIC, key, EventsPayloads.bytes(json),
                    KafkaTestProducer.envelope(messageId, type, UUID.randomUUID().toString()));

            ConsumerRecord<String, String> dead = dlt.awaitRecord(key, KAFKA_TIMEOUT);
            assertThat(dead.value()).as("original payload kept").isEqualTo(json);
            DeadLetterAssertions.assertReachedDltWithoutRetries(broker, TOPIC, key, dead);
        }
        assertThat(listeners.attempts.get(messageId)).as("listener never invoked").isNull();
        assertThat(listeners.received.get(messageId)).isNull();
    }
}
