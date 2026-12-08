package com.homebanking.messaging.it;

import com.homebanking.testing.kafka.KafkaTestProducer;

import com.homebanking.messaging.idempotency.IdempotencyGuard;
import com.homebanking.messaging.it.app.MessagingTestApplication;
import com.homebanking.messaging.it.app.TestListeners;
import jakarta.persistence.EntityExistsException;
import jakarta.persistence.LockTimeoutException;
import jakarta.persistence.PessimisticLockException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;

import java.nio.charset.StandardCharsets;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.SQLTimeoutException;
import java.sql.SQLTransactionRollbackException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Not @Transactional: every step runs in its own transaction, as a consumer does. */
class IdempotencyIntegrationTest extends MessagingIntegrationTestSupport {

    @Autowired
    IdempotencyGuard idempotencyGuard;

    @Autowired
    TestListeners listeners;

    private final AtomicInteger effect = new AtomicInteger();

    private boolean process(String messageId) {
        Boolean applied = transactionTemplate.execute(status -> {
            if (!idempotencyGuard.markProcessed(messageId)) {
                return false;
            }
            return true;
        });
        if (Boolean.TRUE.equals(applied)) {
            effect.incrementAndGet();
        }
        return Boolean.TRUE.equals(applied);
    }

    private long processedRows(String messageId) {
        return transactionTemplate.execute(status -> entityManager
                .createQuery("select count(p) from ProcessedMessage p where p.messageId = :id", Long.class)
                .setParameter("id", messageId)
                .getSingleResult());
    }

    // AC-000-07
    @Test
    void sameMessageIdProcessedTwice_effectAppliedOnce() {
        String messageId = UUID.randomUUID().toString();

        assertThat(process(messageId)).isTrue();
        assertThat(process(messageId)).isFalse();
        assertThat(process(messageId)).isFalse();

        assertThat(effect).hasValue(1);
        assertThat(processedRows(messageId)).isEqualTo(1);
    }

    // AC-000-07
    @Test
    void differentMessageIds_areEachProcessed() {
        assertThat(process(UUID.randomUUID().toString())).isTrue();
        assertThat(process(UUID.randomUUID().toString())).isTrue();
        assertThat(effect).hasValue(2);
    }

    // AC-000-07 (the mark is part of the consumer's transaction: a rollback lets the redelivery be processed)
    @Test
    void whenConsumerTransactionRollsBack_theMessageIsProcessedAgainOnRedelivery() {
        String messageId = UUID.randomUUID().toString();

        transactionTemplate.executeWithoutResult(status -> {
            assertThat(idempotencyGuard.markProcessed(messageId)).isTrue();
            status.setRollbackOnly();
        });

        assertThat(processedRows(messageId)).isZero();
        assertThat(process(messageId)).isTrue();
        assertThat(effect).hasValue(1);
    }

    // AC-000-07 (concurrent redeliveries)
    @Test
    void sameMessageIdProcessedConcurrently_effectAppliedOnce() throws Exception {
        String messageId = UUID.randomUUID().toString();
        int threads = 8;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Throwable> failures = new CopyOnWriteArrayList<>();
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        process(messageId);
                    } catch (RuntimeException concurrentDuplicate) {
                        // a concurrent duplicate may fail (and be retried by Kafka); it must not apply the effect
                        failures.add(concurrentDuplicate);
                    }
                    return null;
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> future : futures) {
                future.get(60, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }

        assertThat(effect).hasValue(1);
        assertThat(processedRows(messageId)).isEqualTo(1);
        assertThat(process(messageId)).isFalse();
        // only the expected kind of failure: a duplicate key or a lock conflict on the processed-message row
        assertThat(failures).allSatisfy(failure -> assertThat(isDuplicateOrLockConflict(failure))
                .as("unexpected failure: %s", failure).isTrue());
    }

    private static boolean isDuplicateOrLockConflict(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            if (t instanceof SQLIntegrityConstraintViolationException
                    || t instanceof SQLTimeoutException
                    || t instanceof SQLTransactionRollbackException
                    || t instanceof DataIntegrityViolationException
                    || t instanceof PessimisticLockingFailureException
                    || t instanceof EntityExistsException
                    || t instanceof LockTimeoutException
                    || t instanceof PessimisticLockException) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    // AC-000-07 (end to end: the same Kafka message delivered 3 times)
    @Test
    void sameKafkaMessageDeliveredThreeTimes_effectAppliedOnce() {
        String messageId = UUID.randomUUID().toString();
        String other = UUID.randomUUID().toString();
        byte[] payload = ("{\"userId\":\"" + UUID.randomUUID() + "\",\"email\":\"dup@example.com\","
                + "\"fullName\":\"Dup\",\"registeredAt\":\"2026-12-07T10:00:00Z\"}").getBytes(StandardCharsets.UTF_8);

        for (int i = 0; i < 3; i++) {
            KafkaTestProducer.send(broker, MessagingTestApplication.IDEMPOTENT, "k", payload,
                    KafkaTestProducer.envelope(messageId, "UserRegistered.v1", UUID.randomUUID().toString()));
        }
        // a different message after the duplicates: once it is processed, the duplicates were too (same key, same partition)
        KafkaTestProducer.send(broker, MessagingTestApplication.IDEMPOTENT, "k", payload,
                KafkaTestProducer.envelope(other, "UserRegistered.v1", UUID.randomUUID().toString()));

        await().atMost(KAFKA_TIMEOUT).until(() -> listeners.effects.containsKey(other));
        assertThat(listeners.deliveries.get(messageId)).isEqualTo(3);
        assertThat(listeners.effects.get(messageId)).isEqualTo(1);
        assertThat(listeners.effects.get(other)).isEqualTo(1);
    }
}
