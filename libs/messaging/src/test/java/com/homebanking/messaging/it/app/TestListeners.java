package com.homebanking.messaging.it.app;

import com.homebanking.contracts.v1.UserRegistered;
import com.homebanking.messaging.InvalidMessageException;
import com.homebanking.messaging.idempotency.IdempotencyGuard;
import com.homebanking.messaging.kafka.HomebankingRetryableTopic;
import com.homebanking.messaging.outbox.OutboxWriter;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.BackOff;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Listeners that play the role of a consuming service. They record what they observe for the assertions. */
@Component
public class TestListeners {

    /** messageId → (topic, time) of every attempt. */
    public final Map<String, List<Attempt>> attempts = new ConcurrentHashMap<>();
    /** messageId → number of deliveries seen by the idempotent listener. */
    public final Map<String, Integer> deliveries = new ConcurrentHashMap<>();
    /** messageId → number of times the effect was committed. */
    public final Map<String, Integer> effects = new ConcurrentHashMap<>();
    /** messageId → MDC seen while processing. */
    public final Map<String, Map<String, String>> observedMdc = new ConcurrentHashMap<>();
    /** messageId → deserialized value received by the D-12 listener ({@link #NULL_VALUE} for a null value). */
    public final Map<String, Object> received = new ConcurrentHashMap<>();
    public static final Object NULL_VALUE = new Object();

    private final IdempotencyGuard idempotencyGuard;
    private final OutboxWriter outboxWriter;
    private final TransactionTemplate transactionTemplate;

    public TestListeners(IdempotencyGuard idempotencyGuard, OutboxWriter outboxWriter,
                         TransactionTemplate transactionTemplate) {
        this.idempotencyGuard = idempotencyGuard;
        this.outboxWriter = outboxWriter;
        this.transactionTemplate = transactionTemplate;
    }

    public record Attempt(String topic, Instant at) {
    }

    @HomebankingRetryableTopic
    @KafkaListener(topics = MessagingTestApplication.ALWAYS_FAILS, groupId = "it-always-fails")
    void alwaysFails(ConsumerRecord<String, Object> record) {
        recordAttempt(record);
        throw new IllegalStateException("always fails");
    }

    @HomebankingRetryableTopic
    @KafkaListener(topics = MessagingTestApplication.POISON, groupId = "it-poison")
    void poison(ConsumerRecord<String, Object> record) {
        recordAttempt(record);
    }

    @HomebankingRetryableTopic
    @KafkaListener(topics = MessagingTestApplication.INVALID, groupId = "it-invalid")
    void invalid(ConsumerRecord<String, Object> record) {
        recordAttempt(record);
        throw new InvalidMessageException("invalid message");
    }

    /** D-07: InvalidMessageException is non-retryable also for a plain {@code @RetryableTopic}. */
    @RetryableTopic
    @KafkaListener(topics = MessagingTestApplication.INVALID_PLAIN, groupId = "it-invalid-plain")
    void invalidPlain(ConsumerRecord<String, Object> record) {
        recordAttempt(record);
        throw new InvalidMessageException("invalid message");
    }

    /** D-13: no retry annotation at all; always throws a retryable exception. */
    @KafkaListener(topics = MessagingTestApplication.GLOBAL_FAILS, groupId = "it-global-fails")
    void globalFails(ConsumerRecord<String, Object> record) {
        recordAttempt(record);
        throw new IllegalStateException("always fails");
    }

    /** D-13 + D-07: no retry annotation; throws InvalidMessageException. */
    @KafkaListener(topics = MessagingTestApplication.GLOBAL_INVALID, groupId = "it-global-invalid")
    void globalInvalid(ConsumerRecord<String, Object> record) {
        recordAttempt(record);
        throw new InvalidMessageException("invalid message");
    }

    /** D-12 / D-13: no retry annotation; records the deserialized payload it receives. */
    @KafkaListener(topics = MessagingTestApplication.GLOBAL_AMOUNTS, groupId = "it-global-amounts")
    void globalAmounts(ConsumerRecord<String, Object> record) {
        recordAttempt(record);
        received.put(header(record, "messageId"), record.value() == null ? NULL_VALUE : record.value());
    }

    /** D-13: its own @RetryableTopic with settings different from the global ones. */
    @RetryableTopic(attempts = "2", backOff = @BackOff(delay = 300),
            retryTopicSuffix = "-custom-retry", dltTopicSuffix = "-custom-dlt")
    @KafkaListener(topics = MessagingTestApplication.CUSTOM_RETRY, groupId = "it-custom-retry")
    void customRetry(ConsumerRecord<String, Object> record) {
        recordAttempt(record);
        throw new IllegalStateException("always fails");
    }

    @KafkaListener(topics = MessagingTestApplication.IDEMPOTENT, groupId = "it-idempotent")
    void idempotent(ConsumerRecord<String, Object> record) {
        String messageId = header(record, "messageId");
        deliveries.merge(messageId, 1, Integer::sum);
        Boolean first = transactionTemplate.execute(status -> idempotencyGuard.markProcessed(messageId));
        if (Boolean.TRUE.equals(first)) {
            effects.merge(messageId, 1, Integer::sum);
        }
    }

    /** Captures the MDC and writes a follow-up message to the outbox while processing. */
    @KafkaListener(topics = MessagingTestApplication.CORRELATION_IN, groupId = "it-correlation")
    void correlation(ConsumerRecord<String, Object> record) {
        Map<String, String> mdc = new HashMap<>();
        mdc.put("correlationId", MDC.get("correlationId"));
        mdc.put("causationId", MDC.get("causationId"));
        observedMdc.put(header(record, "messageId"), mdc);
        transactionTemplate.executeWithoutResult(status -> outboxWriter.write(
                MessagingTestApplication.CORRELATION_OUT, record.key(),
                new UserRegistered(UUID.randomUUID(), "follow@example.com", "Follow Up", Instant.now())));
    }

    private void recordAttempt(ConsumerRecord<String, Object> record) {
        attempts.computeIfAbsent(header(record, "messageId"), id -> new CopyOnWriteArrayList<>())
                .add(new Attempt(record.topic(), Instant.now()));
    }

    static String header(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? "none" : new String(header.value(), StandardCharsets.UTF_8);
    }
}
