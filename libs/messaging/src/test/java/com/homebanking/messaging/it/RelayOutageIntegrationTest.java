package com.homebanking.messaging.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;

import com.homebanking.contracts.v1.UserRegistered;
import com.homebanking.messaging.correlation.CorrelationIdFilter;
import com.homebanking.messaging.it.outage.RelayOutageTestApplication;
import com.homebanking.messaging.outbox.OutboxMessage;
import com.homebanking.messaging.outbox.OutboxWriter;
import jakarta.persistence.EntityManager;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * AC-000-06. The service starts while Kafka is unreachable (bootstrap points to a closed port). Then Kafka "comes back":
 * the producer is pointed at the embedded broker, as a reconnect would do.
 */
@SpringBootTest(classes = RelayOutageTestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "spring.kafka.bootstrap-servers=localhost:1",
                "spring.kafka.producer.properties.max.block.ms=1000",
                "spring.kafka.producer.properties.request.timeout.ms=1000",
                "spring.kafka.producer.properties.delivery.timeout.ms=2000",
                "spring.kafka.producer.properties.reconnect.backoff.max.ms=500"})
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 1, topics = RelayOutageTestApplication.TOPIC)
class RelayOutageIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    OutboxWriter outboxWriter;

    @Autowired
    TransactionTemplate transactionTemplate;

    @Autowired
    EntityManager entityManager;

    @Autowired
    DefaultKafkaProducerFactory<?, ?> producerFactory;

    @Autowired
    EmbeddedKafkaBroker broker;

    @Autowired
    ApplicationContext context;

    private List<OutboxMessage> rows(String key) {
        return transactionTemplate.execute(status -> entityManager
                .createQuery("select m from OutboxMessage m where m.messageKey = :key order by m.id", OutboxMessage.class)
                .setParameter("key", key)
                .getResultList());
    }

    // AC-000-06
    @Test
    void whileKafkaIsDown_rowsStayUnpublished_andAreAllSentInOrderWhenItComesBack() {
        String key = UUID.randomUUID().toString();
        List<UserRegistered> events = List.of(
                new UserRegistered(UUID.randomUUID(), "o1@example.com", "One", Instant.now()),
                new UserRegistered(UUID.randomUUID(), "o2@example.com", "Two", Instant.now()),
                new UserRegistered(UUID.randomUUID(), "o3@example.com", "Three", Instant.now()));
        events.forEach(e -> transactionTemplate.executeWithoutResult(s ->
                outboxWriter.write(RelayOutageTestApplication.TOPIC, key, e)));

        // several relay runs (every 500 ms) fail: nothing is marked as published
        await().during(Duration.ofSeconds(4)).atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(rows(key)).hasSize(3).allSatisfy(r -> assertThat(r.getPublishedAt()).isNull()));

        try (KafkaTestConsumer probe = KafkaTestConsumer.forTopics(broker, RelayOutageTestApplication.TOPIC)) {
            assertThat(probe.withKey(key)).isEmpty();

            // Kafka comes back
            producerFactory.updateConfigs(Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString()));
            producerFactory.reset();

            await().atMost(Duration.ofSeconds(90)).until(() -> probe.withKey(key).size() >= 3);
            List<UserRegistered> received = probe.withKey(key).stream()
                    .map(r -> JSON.readValue(r.value(), UserRegistered.class)).distinct().toList();
            assertThat(received).containsExactlyElementsOf(events);
        }
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(rows(key)).allSatisfy(r -> assertThat(r.getPublishedAt()).isNotNull()));
    }

    // D-09: the correlation filter is only active in servlet web apps
    @Test
    void correlationFilter_isNotRegisteredOutsideAServletApp() {
        assertThat(context.getBeansOfType(CorrelationIdFilter.class)).isEmpty();
    }
}
