package com.homebanking.messaging.it;

import com.homebanking.contracts.v1.UserRegistered;
import com.homebanking.messaging.it.outage.RelayOutageTestApplication;
import com.homebanking.messaging.outbox.OutboxRelay;
import com.homebanking.messaging.outbox.OutboxWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * H-12: a blocked outbox (a row that keeps failing past the H-1 threshold, default 10) is visible on
 * {@code /actuator/health} through an {@code outbox} component: DOWN with details (blocked row messageId, topic,
 * failure count, since) and UP again once the streak resets. No periodic log reminder. The relay is driven by hand
 * ({@code relay.enabled=false}), Kafka is unreachable at start and "comes back" by repointing the producer.
 */
@SpringBootTest(classes = RelayOutageTestApplication.class,
        properties = {
                "spring.kafka.bootstrap-servers=localhost:1",
                "spring.kafka.producer.properties.max.block.ms=300",
                "spring.kafka.producer.properties.request.timeout.ms=300",
                "spring.kafka.producer.properties.delivery.timeout.ms=600",
                "spring.kafka.producer.properties.reconnect.backoff.max.ms=200",
                "homebanking.messaging.outbox.relay.enabled=false",
                "management.endpoints.web.exposure.include=health",
                "management.endpoint.health.show-details=always"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 1, topics = OutboxHealthIntegrationTest.TOPIC)
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class OutboxHealthIntegrationTest {

    static final String TOPIC = "test.outbox-health";
    private static final int THRESHOLD = 10;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    MockMvc mvc;
    @Autowired
    OutboxWriter outboxWriter;
    @Autowired
    OutboxRelay relay;
    @Autowired
    TransactionTemplate transactionTemplate;
    @Autowired
    DefaultKafkaProducerFactory<?, ?> producerFactory;
    @Autowired
    EmbeddedKafkaBroker broker;

    private String write(String key, String name) {
        UUID id = transactionTemplate.execute(s -> outboxWriter.write(TOPIC, key,
                new UserRegistered(UUID.randomUUID(), name + "@example.com", name, Instant.now())));
        return String.valueOf(id);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> outboxHealth(int expectedHttpStatus) throws Exception {
        MvcResult result = mvc.perform(get("/actuator/health")).andReturn();
        assertThat(result.getResponse().getStatus()).as("overall health HTTP status").isEqualTo(expectedHttpStatus);
        Map<String, Object> body = JSON.readValue(result.getResponse().getContentAsString(), Map.class);
        Map<String, Object> components = (Map<String, Object>) body.get("components");
        assertThat(components).as("health components").containsKey("outbox");
        return (Map<String, Object>) components.get("outbox");
    }

    // H-12
    @Test
    void outboxHealth_isUp_thenDownWithDetailsPastTheThreshold_andUpAgainWhenTheStreakResets(CapturedOutput output)
            throws Exception {
        String key = UUID.randomUUID().toString();
        assertThat(outboxHealth(200).get("status")).as("nothing pending").isEqualTo("UP");

        String blocked = write(key, "blocked-person");
        String behind = write(key, "behind-person");
        for (int run = 1; run < THRESHOLD; run++) {
            relay.publishPending();
        }
        assertThat(outboxHealth(200).get("status")).as("below the threshold: still UP").isEqualTo("UP");

        relay.publishPending();
        Map<String, Object> down = outboxHealth(503);
        assertThat(down.get("status")).isEqualTo("DOWN");
        @SuppressWarnings("unchecked")
        Map<String, Object> details = (Map<String, Object>) down.get("details");
        assertThat(details.toString()).contains(blocked).doesNotContain(behind);
        assertThat(details.values()).as("details expose the blocked row's messageId").contains(blocked);
        assertThat(details.values()).as("details expose the topic").contains(TOPIC);
        assertThat(details.entrySet().stream().filter(e -> e.getValue() instanceof Number)
                .map(e -> ((Number) e.getValue()).intValue()))
                .as("details expose the failure count (>= threshold)").anyMatch(n -> n >= THRESHOLD);
        assertThat(details.values().stream().filter(v -> v instanceof String s && s.matches("\\d{4}-\\d{2}-\\d{2}T.*"))
                .findAny()).as("details expose since (an instant)").isPresent();
        assertThat(details.toString()).as("never the payload").doesNotContain("@example.com");

        // no periodic log reminder: more failing runs add no further ERROR line for the row
        long errorsBefore = output.getAll().lines().filter(l -> l.contains(" ERROR ") && l.contains(blocked)).count();
        for (int run = 0; run < 2 * THRESHOLD; run++) {
            relay.publishPending();
        }
        assertThat(output.getAll().lines().filter(l -> l.contains(" ERROR ") && l.contains(blocked)).count())
                .as("no periodic reminder in the log").isEqualTo(errorsBefore);
        assertThat(outboxHealth(503).get("status")).isEqualTo("DOWN");

        // Kafka comes back: the row is sent, the streak resets, health is UP again
        producerFactory.updateConfigs(Map.of("bootstrap.servers", broker.getBrokersAsString()));
        producerFactory.reset();
        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
            relay.publishPending();
            assertThat(outboxHealth(200).get("status")).isEqualTo("UP");
        });
        assertThat(outboxHealth(200).toString()).as("no blocked row reported when UP").doesNotContain(blocked);
    }
}
