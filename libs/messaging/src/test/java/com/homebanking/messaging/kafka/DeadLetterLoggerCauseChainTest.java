package com.homebanking.messaging.kafka;

import com.homebanking.messaging.InvalidMessageException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * H-9: the cause walk in DLT logging (D-16) is bounded: a self-referencing, cyclic or endless cause chain never hangs
 * the log call, and the D-16 line is still written ("Sending message to DLT", with the reason).
 */
@ExtendWith(OutputCaptureExtension.class)
class DeadLetterLoggerCauseChainTest {

    private static final Duration LIMIT = Duration.ofSeconds(5);

    /** An exception whose cause is itself (Throwable#getCause normally hides that). */
    static final class SelfCaused extends RuntimeException {
        SelfCaused(String message) {
            super(message);
        }

        @Override
        public synchronized Throwable getCause() {
            return this;
        }
    }

    /** An endless, never-repeating chain: every call returns a brand-new cause. */
    static final class Endless extends RuntimeException {
        Endless() {
            super("endless");
        }

        @Override
        public synchronized Throwable getCause() {
            return new Endless();
        }
    }

    private static ConsumerRecord<Object, Object> record(String messageId) {
        ConsumerRecord<Object, Object> record = new ConsumerRecord<>("orders.events", 0, 0L, "key", "{}");
        record.headers().add(new RecordHeader("messageId", messageId.getBytes(StandardCharsets.UTF_8)));
        record.headers().add(new RecordHeader("messageType", "UserRegistered.v1".getBytes(StandardCharsets.UTF_8)));
        return record;
    }

    private static List<String> lines(CapturedOutput output, String messageId) {
        return output.getAll().lines().filter(l -> l.contains(messageId)).toList();
    }

    // H-9: a self-referencing cause does not hang DLT logging
    @Test
    void selfReferencingCause_doesNotHang_andIsLogged(CapturedOutput output) {
        String messageId = UUID.randomUUID().toString();
        assertTimeoutPreemptively(LIMIT, () ->
                DeadLetterLogger.logSentToDlt(record(messageId), "orders.events-dlt", new SelfCaused("self boom")));
        assertThat(lines(output, messageId)).singleElement().asString()
                .contains("Sending message to DLT", "self boom");
    }

    // H-9: a cycle of two causes (A -> B -> A) does not hang DLT logging
    @Test
    void cyclicCauseChain_doesNotHang_andIsLogged(CapturedOutput output) {
        RuntimeException a = new RuntimeException("cycle a");
        RuntimeException b = new RuntimeException("cycle b", a);
        a.initCause(b);
        String messageId = UUID.randomUUID().toString();
        assertTimeoutPreemptively(LIMIT, () ->
                DeadLetterLogger.logSentToDlt(record(messageId), "orders.events-dlt", a));
        assertThat(lines(output, messageId)).singleElement().asString()
                .contains("Sending message to DLT")
                .containsPattern("cycle [ab]");
    }

    // H-9 + D-16: in a cyclic chain our own validation reason is still the one reported
    @Test
    void cyclicCauseChainWithInvalidMessage_reportsTheValidationReason(CapturedOutput output) {
        RuntimeException wrapper = new RuntimeException("listener failed");
        InvalidMessageException invalid = new InvalidMessageException("validation reason xyz");
        wrapper.initCause(invalid);
        invalid.initCause(wrapper);
        String messageId = UUID.randomUUID().toString();
        assertTimeoutPreemptively(LIMIT, () ->
                DeadLetterLogger.logSentToDlt(record(messageId), "orders.events-dlt", wrapper));
        assertThat(lines(output, messageId)).singleElement().asString().contains("validation reason xyz");
    }

    // H-9: an endless chain (a new cause on every call) is cut off: the walk is bounded
    @Test
    void endlessCauseChain_isBounded(CapturedOutput output) {
        String messageId = UUID.randomUUID().toString();
        assertTimeoutPreemptively(LIMIT, () ->
                DeadLetterLogger.logSentToDlt(record(messageId), "orders.events-dlt", new Endless()));
        assertThat(lines(output, messageId)).singleElement().asString().contains("Sending message to DLT", "endless");
    }

    // H-9: a very deep (finite) chain is logged quickly
    @Test
    void veryDeepCauseChain_isLoggedQuickly(CapturedOutput output) {
        Throwable chain = new IllegalStateException("deepest");
        for (int i = 0; i < 100_000; i++) {
            chain = new RuntimeException("level " + i, chain);
        }
        Throwable failure = chain;
        String messageId = UUID.randomUUID().toString();
        assertTimeoutPreemptively(LIMIT, () ->
                DeadLetterLogger.logSentToDlt(record(messageId), "orders.events-dlt", failure));
        assertThat(lines(output, messageId)).singleElement().asString().contains("Sending message to DLT");
    }
}
