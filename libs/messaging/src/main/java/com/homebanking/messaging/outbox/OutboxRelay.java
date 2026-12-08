package com.homebanking.messaging.outbox;

import jakarta.persistence.EntityManager;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Publishes unpublished outbox rows in creation order, every {@code interval} (500 ms by default).
 * {@code publishedAt} is set only after the broker acknowledges the send. The first failed send stops the batch, so
 * later rows are never published before earlier ones; they are all retried on the next run (no loss while Kafka is
 * unavailable). Delivery is at-least-once: consumers deduplicate by {@code messageId}.
 */
public class OutboxRelay implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final TypeReference<Map<String, String>> HEADERS_TYPE = new TypeReference<>() {
    };

    private final EntityManager entityManager;
    private final TransactionTemplate transactionTemplate;
    private final KafkaTemplate<Object, Object> kafkaTemplate;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final Duration interval;
    private final Duration sendTimeout;
    private final int batchSize;
    private final boolean autoStartup;

    private volatile ScheduledExecutorService executor;

    public OutboxRelay(EntityManager entityManager, TransactionTemplate transactionTemplate,
                       KafkaTemplate<Object, Object> kafkaTemplate, JsonMapper jsonMapper, Clock clock,
                       Duration interval, Duration sendTimeout, int batchSize, boolean autoStartup) {
        this.entityManager = entityManager;
        this.transactionTemplate = transactionTemplate;
        this.kafkaTemplate = kafkaTemplate;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        this.interval = interval;
        this.sendTimeout = sendTimeout;
        this.batchSize = batchSize;
        this.autoStartup = autoStartup;
    }

    /**
     * Publishes pending rows until there are none left or a send fails.
     *
     * @return how many rows were published
     */
    public synchronized int publishPending() {
        int published = 0;
        while (true) {
            List<OutboxMessage> batch = loadBatch();
            for (OutboxMessage message : batch) {
                if (!publish(message)) {
                    return published;
                }
                published++;
            }
            if (batch.size() < batchSize) {
                return published;
            }
        }
    }

    private List<OutboxMessage> loadBatch() {
        List<OutboxMessage> rows = transactionTemplate.execute(status -> entityManager
                .createQuery("select m from OutboxMessage m where m.publishedAt is null order by m.id",
                        OutboxMessage.class)
                .setMaxResults(batchSize)
                .getResultList());
        return rows == null ? List.of() : rows;
    }

    private boolean publish(OutboxMessage message) {
        try {
            ProducerRecord<Object, Object> record = toRecord(message);
            kafkaTemplate.send(record).get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            log.warn("Outbox relay could not publish message {} to {} (will retry): {}",
                    message.getId(), message.getTopic(), e.toString());
            return false;
        }
        transactionTemplate.executeWithoutResult(status -> entityManager
                .createQuery("update OutboxMessage m set m.publishedAt = :now where m.id = :id")
                .setParameter("now", clock.instant())
                .setParameter("id", message.getId())
                .executeUpdate());
        return true;
    }

    private ProducerRecord<Object, Object> toRecord(OutboxMessage message) {
        Map<String, String> headers = jsonMapper.readValue(message.getHeaders(), HEADERS_TYPE);
        List<org.apache.kafka.common.header.Header> kafkaHeaders = new ArrayList<>(headers.size());
        headers.forEach((name, value) ->
                kafkaHeaders.add(new RecordHeader(name, value.getBytes(StandardCharsets.UTF_8))));
        return new ProducerRecord<>(message.getTopic(), null, message.getMessageKey(), message.getPayload(),
                kafkaHeaders);
    }

    private void runSafely() {
        try {
            publishPending();
        } catch (RuntimeException e) {
            log.warn("Outbox relay run failed (will retry): {}", e.toString());
        }
    }

    @Override
    public void start() {
        if (executor != null) {
            return;
        }
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "outbox-relay");
            thread.setDaemon(true);
            return thread;
        });
        scheduler.scheduleWithFixedDelay(this::runSafely, interval.toMillis(), interval.toMillis(),
                TimeUnit.MILLISECONDS);
        executor = scheduler;
    }

    @Override
    public void stop() {
        ScheduledExecutorService scheduler = executor;
        executor = null;
        if (scheduler != null) {
            scheduler.shutdown();
            try {
                if (!scheduler.awaitTermination(sendTimeout.toMillis(), TimeUnit.MILLISECONDS)) {
                    scheduler.shutdownNow();
                }
            } catch (InterruptedException e) {
                scheduler.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean isRunning() {
        return executor != null;
    }

    /** {@code false} when {@code homebanking.messaging.outbox.relay.enabled=false} (then call {@link #publishPending()}). */
    @Override
    public boolean isAutoStartup() {
        return autoStartup;
    }
}
