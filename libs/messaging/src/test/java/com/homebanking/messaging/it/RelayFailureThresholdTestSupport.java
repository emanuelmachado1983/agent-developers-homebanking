package com.homebanking.messaging.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;

import com.homebanking.contracts.v1.UserRegistered;
import com.homebanking.messaging.it.outage.RelayOutageTestApplication;
import com.homebanking.messaging.it.outage.SendCountingInterceptor;
import com.homebanking.messaging.outbox.OutboxMessage;
import com.homebanking.messaging.outbox.OutboxRelay;
import com.homebanking.messaging.outbox.OutboxWriter;
import jakarta.persistence.EntityManager;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * H-1 support: a non-web service with only the messaging library, its relay <strong>not</strong> scheduled
 * ({@code relay.enabled=false}) so each {@link OutboxRelay#publishPending()} call is exactly one relay run, and Kafka
 * unreachable at start (bootstrap on a closed port). Kafka "comes back" by pointing the producer at the embedded broker.
 * A test producer interceptor counts the send attempts per messageId.
 */
@SpringBootTest(classes = RelayOutageTestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "spring.kafka.bootstrap-servers=localhost:1",
                "spring.kafka.producer.properties.max.block.ms=300",
                "spring.kafka.producer.properties.request.timeout.ms=300",
                "spring.kafka.producer.properties.delivery.timeout.ms=600",
                "spring.kafka.producer.properties.reconnect.backoff.max.ms=200",
                "spring.kafka.producer.properties.interceptor.classes="
                        + "com.homebanking.messaging.it.outage.SendCountingInterceptor",
                "homebanking.messaging.outbox.relay.enabled=false"})
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 1, topics = RelayFailureThresholdTestSupport.TOPIC)
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
abstract class RelayFailureThresholdTestSupport {

    static final String TOPIC = "test.relay-threshold";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    OutboxWriter outboxWriter;

    @Autowired
    OutboxRelay relay;

    @Autowired
    TransactionTemplate transactionTemplate;

    @Autowired
    EntityManager entityManager;

    @Autowired
    DefaultKafkaProducerFactory<?, ?> producerFactory;

    @Autowired
    EmbeddedKafkaBroker broker;

    /** Writes one message in its own committed transaction; returns its messageId. */
    String write(String key, String name) {
        UUID messageId = transactionTemplate.execute(s -> outboxWriter.write(TOPIC, key,
                new UserRegistered(UUID.randomUUID(), name + "@example.com", name, Instant.now())));
        return String.valueOf(messageId);
    }

    List<OutboxMessage> rows(String key) {
        return transactionTemplate.execute(s -> entityManager
                .createQuery("select m from OutboxMessage m where m.messageKey = :key order by m.id", OutboxMessage.class)
                .setParameter("key", key)
                .getResultList());
    }

    static List<String> errorLines(CapturedOutput output, String messageId) {
        return output.getAll().lines().filter(l -> l.contains(" ERROR ") && l.contains(messageId)).toList();
    }

    void kafkaComesBack() {
        producerFactory.updateConfigs(Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString()));
        producerFactory.reset();
    }

    void kafkaGoesDown() {
        producerFactory.updateConfigs(Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:1"));
        producerFactory.reset();
    }

    /**
     * The scenario of H-1 with the given threshold N: the first row fails N-1 times without ERROR, the N-th failure
     * logs one ERROR (messageId + messageType, no DB id), further failures don't log again, later rows are never
     * attempted (strict order) and everything is delivered in order when Kafka comes back.
     */
    void assertThresholdScenario(CapturedOutput output, int threshold) {
        String key = UUID.randomUUID().toString();
        String first = write(key, "first");
        String second = write(key, "second");
        String third = write(key, "third");
        Long firstDbId = rows(key).getFirst().getId();

        for (int run = 1; run < threshold; run++) {
            relay.publishPending();
            assertThat(errorLines(output, first)).as("no ERROR after %d failures (threshold %d)", run, threshold)
                    .isEmpty();
        }
        relay.publishPending();
        assertThat(errorLines(output, first)).as("one ERROR when the threshold is reached").hasSize(1);
        String error = errorLines(output, first).getFirst();
        assertThat(error).contains(first, "UserRegistered.v1");
        assertThat(error).as("identified by messageId, not by DB id")
                .doesNotContainPattern("(?i)\\b(id|row)\\s*[=:#]?\\s*" + Pattern.quote(String.valueOf(firstDbId)) + "\\b");

        for (int run = 0; run < 2 * threshold; run++) {
            relay.publishPending();
        }
        assertThat(errorLines(output, first)).as("once per threshold crossing, not on every run").hasSize(1);

        assertThat(SendCountingInterceptor.attemptsOf(first)).as("the first row is retried on every run")
                .isEqualTo(3 * threshold);
        assertThat(SendCountingInterceptor.attemptsOf(second)).as("strict order: later rows wait").isZero();
        assertThat(SendCountingInterceptor.attemptsOf(third)).as("strict order: later rows wait").isZero();
        assertThat(rows(key)).hasSize(3).allSatisfy(r -> assertThat(r.getPublishedAt()).isNull());
        assertThat(output.getAll().lines().filter(l -> l.contains("OutboxRelay") && l.contains(first)))
                .as("relay log lines about the row use its messageId").isNotEmpty();

        // Kafka comes back: every row is delivered, in creation order (no loss)
        kafkaComesBack();
        try (KafkaTestConsumer probe = KafkaTestConsumer.forTopics(broker, TOPIC)) {
            await().atMost(Duration.ofSeconds(60)).until(() -> {
                relay.publishPending();
                return rows(key).stream().allMatch(r -> r.getPublishedAt() != null);
            });
            await().atMost(Duration.ofSeconds(30)).until(() -> probe.withKey(key).size() >= 3);
            List<String> delivered = probe.withKey(key).stream()
                    .map((ConsumerRecord<String, String> r) -> KafkaTestConsumer.headerValues(r, "messageId").getFirst())
                    .distinct().toList();
            assertThat(delivered).containsExactly(first, second, third);
        }

        // A new failure streak is a new threshold crossing: logged again, for the row that is now blocked
        kafkaGoesDown();
        String fourth = write(key, "fourth");
        for (int run = 0; run < threshold; run++) {
            relay.publishPending();
        }
        assertThat(errorLines(output, fourth)).as("new crossing, new ERROR").hasSize(1);
        assertThat(errorLines(output, first)).as("the old row is not logged again").hasSize(1);
        decodeHeadersSanity(key);
    }

    /** The stored headers are JSON with the messageId (sanity for the "messageId, not DB id" assertions). */
    private void decodeHeadersSanity(String key) {
        rows(key).forEach(r -> assertThat(JSON.readTree(r.getHeaders()).has("messageId")).isTrue());
    }
}
