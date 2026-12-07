package com.homebanking.transfers;

import com.homebanking.messaging.idempotency.IdempotencyGuard;
import com.homebanking.messaging.outbox.OutboxWriter;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.TopicDescription;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@EmbeddedKafka(brokerProperties = {"group.initial.rebalance.delay.ms=0", "offsets.topic.num.partitions=1"})
class TransfersServiceApplicationTest {

    /** Topics this service produces (docs/EVENTS.md). */
    private static final List<String> PRODUCED_TOPICS = List.of("accounts.commands", "transfers.events");

    @LocalServerPort
    int port;

    @Autowired
    EmbeddedKafkaBroker broker;

    @Autowired
    ApplicationContext context;

    // AC-000-02
    @Test
    void startsWithKafkaUp_andHealthIsUp() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/actuator/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body().replace(" ", "")).contains("\"status\":\"UP\"");
    }

    // SPEC-000 §3: the service only adds the dependency; the messaging library is wired in
    @Test
    void messagingLibraryIsAutoConfigured() {
        assertThat(context.getBeanNamesForType(OutboxWriter.class)).hasSize(1);
        assertThat(context.getBeanNamesForType(IdempotencyGuard.class)).hasSize(1);
    }

    // SPEC-000 §3: NewTopic for each produced topic, 3 partitions, replication 1
    @Test
    void producedTopicsAreCreatedWithThreePartitionsAndReplicationOne() {
        try (AdminClient admin = AdminClient.create(Map.of("bootstrap.servers", broker.getBrokersAsString()))) {
            await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> {
                Map<String, TopicDescription> topics =
                        admin.describeTopics(PRODUCED_TOPICS).allTopicNames().get(10, TimeUnit.SECONDS);
                assertThat(topics).containsOnlyKeys(PRODUCED_TOPICS);
                topics.values().forEach(topic -> {
                    assertThat(topic.partitions()).as(topic.name()).hasSize(3);
                    topic.partitions().forEach(p -> assertThat(p.replicas()).as(topic.name()).hasSize(1));
                });
            });
        }
    }
}
