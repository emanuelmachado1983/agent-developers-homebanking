package com.homebanking.messaging.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;

import com.homebanking.contracts.v1.UserRegistered;
import com.homebanking.messaging.it.outage.RelayOutageTestApplication;
import com.homebanking.messaging.it.outage.SendCountingInterceptor;
import com.homebanking.messaging.outbox.OutboxMessage;
import com.homebanking.messaging.outbox.OutboxWriter;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * H-1 with the relay running as in production (every 500 ms) and Kafka up: a "poison" row (its topic name is rejected
 * by the broker) blocks the rows behind it (strict order), is logged at ERROR once when it reaches the configured
 * number of consecutive failures (not every 500 ms), and once it is fixed everything is delivered in order.
 */
@SpringBootTest(classes = RelayOutageTestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
                "spring.kafka.producer.properties.max.block.ms=1000",
                "spring.kafka.producer.properties.interceptor.classes="
                        + "com.homebanking.messaging.it.outage.SendCountingInterceptor",
                "homebanking.messaging.outbox.relay.failure-threshold=3"})
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 1, topics = RelayPoisonRowIntegrationTest.TOPIC)
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class RelayPoisonRowIntegrationTest {

    static final String TOPIC = "test.relay-poison";
    private static final String ILLEGAL_TOPIC = "illegal topic name!";

    @Autowired
    OutboxWriter outboxWriter;

    @Autowired
    TransactionTemplate transactionTemplate;

    @Autowired
    EntityManager entityManager;

    @Autowired
    EmbeddedKafkaBroker broker;

    private String write(String topic, String key, String name) {
        UUID messageId = transactionTemplate.execute(s -> outboxWriter.write(topic, key,
                new UserRegistered(UUID.randomUUID(), name + "@example.com", name, Instant.now())));
        return String.valueOf(messageId);
    }

    private List<OutboxMessage> rows(String key) {
        return transactionTemplate.execute(s -> entityManager
                .createQuery("select m from OutboxMessage m where m.messageKey = :key order by m.id", OutboxMessage.class)
                .setParameter("key", key)
                .getResultList());
    }

    // H-1 (scheduled relay, threshold 3, real poison row while Kafka is up)
    @Test
    void poisonRow_blocksLaterRows_isLoggedOnceAtError_notEveryRun_andAllAreDeliveredInOrderOnceFixed(
            CapturedOutput output) {
        String key = UUID.randomUUID().toString();
        String poison = write(ILLEGAL_TOPIC, key, "poison");
        String next = write(TOPIC, key, "next");

        // many relay runs (every 500 ms) fail on the poison row
        await().atMost(Duration.ofSeconds(60)).until(() -> SendCountingInterceptor.attemptsOf(poison) >= 10);
        assertThat(RelayFailureThresholdTestSupport.errorLines(output, poison))
                .as("one ERROR for the whole streak, not one per 500 ms run").hasSize(1);
        assertThat(RelayFailureThresholdTestSupport.errorLines(output, poison).getFirst())
                .contains(poison, "UserRegistered.v1");
        assertThat(SendCountingInterceptor.attemptsOf(next)).as("strict order: the next row is never attempted").isZero();
        assertThat(rows(key)).allSatisfy(r -> assertThat(r.getPublishedAt()).isNull());

        // an operator fixes the row: both are delivered, in creation order
        transactionTemplate.executeWithoutResult(s -> entityManager
                .createQuery("update OutboxMessage m set m.topic = :topic where m.messageKey = :key and m.topic = :bad")
                .setParameter("topic", TOPIC).setParameter("key", key).setParameter("bad", ILLEGAL_TOPIC)
                .executeUpdate());
        try (KafkaTestConsumer probe = KafkaTestConsumer.forTopics(broker, TOPIC)) {
            await().atMost(Duration.ofSeconds(60)).until(() -> probe.withKey(key).size() >= 2);
            assertThat(probe.withKey(key).stream().map(r -> KafkaTestConsumer.headerValues(r, "messageId").getFirst())
                    .distinct().toList()).containsExactly(poison, next);
        }
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(rows(key)).allSatisfy(r -> assertThat(r.getPublishedAt()).isNotNull()));
        assertThat(RelayFailureThresholdTestSupport.errorLines(output, poison)).hasSize(1);
    }
}
