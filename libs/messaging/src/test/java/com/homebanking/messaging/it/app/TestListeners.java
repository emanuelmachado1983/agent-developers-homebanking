package com.homebanking.messaging.it.app;

import com.homebanking.contracts.v1.UserRegistered;
import com.homebanking.messaging.InvalidMessageException;
import com.homebanking.messaging.idempotency.IdempotencyGuard;
import com.homebanking.messaging.kafka.HomebankingRetryableTopic;
import com.homebanking.messaging.outbox.OutboxWriter;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.MDC;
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
