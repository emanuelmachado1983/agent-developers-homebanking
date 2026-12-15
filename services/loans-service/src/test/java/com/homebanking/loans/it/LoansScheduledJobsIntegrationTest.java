package com.homebanking.loans.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * The two jobs run by themselves when scheduling is enabled (real clock, tiny day-length): the timeout job re-sends the
 * disbursement and the collection job starts the first installment on its due date. AC-014-05, AC-014-09.
 */
@SpringBootTest(properties = {"spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "loans.day-length=10ms",
        "loans.collection.scheduling-enabled=true", "loans.collection.scan-interval=100ms",
        "loans.saga.timeout.scheduling-enabled=true", "loans.saga.timeout.scan-interval=100ms",
        "loans.saga.timeout.first=1s", "loans.saga.timeout.max=2s"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 3,
        topics = {"accounts.events", "accounts.commands", "loans.replies", "accounts.events-dlt",
                "loans.replies-dlt"},
        brokerProperties = {"group.initial.rebalance.delay.ms=0", "offsets.topic.num.partitions=1"})
class LoansScheduledJobsIntegrationTest {

    static final Duration TIMEOUT = Duration.ofSeconds(90);
    static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    EmbeddedKafkaBroker broker;

    private KafkaTestConsumer commands;

    @AfterEach
    void close() {
        if (commands != null) {
            commands.close();
        }
    }

    // AC-014-05, AC-014-09
    @Test
    void scheduledJobs_resendTheDisbursement_andCollectTheFirstInstallmentOnTheirOwn() throws Exception {
        commands = KafkaTestConsumer.forTopics(broker, "accounts.commands");
        UUID owner = UUID.randomUUID();
        String account = String.format("%010d", ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_999_999_999L));
        String opened = "{\"accountNumber\":\"" + account + "\",\"ownerId\":\"" + owner
                + "\",\"type\":\"CAJA_AHORRO\",\"currency\":\"ARS\",\"openedAt\":\"2026-12-09T10:00:00Z\"}";
        KafkaTestProducer.send(broker, "accounts.events", account, opened,
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), "AccountOpened.v1", "c"));
        await().atMost(TIMEOUT).until(() -> jdbc.queryForObject(
                "select count(*) from account_replica where account_number = ?", Integer.class, account) == 1);
        MvcResult created = mvc.perform(post("/api/loans").contentType(MediaType.APPLICATION_JSON)
                .header("X-User-Id", owner.toString())
                .content("{\"accountNumber\":\"" + account + "\",\"amount\":\"10000.00\",\"termMonths\":6}"))
                .andReturn();
        assertThat(created.getResponse().getStatus()).isEqualTo(202);
        @SuppressWarnings("unchecked")
        Map<String, Object> accepted = JSON.readValue(created.getResponse().getContentAsString(), Map.class);
        UUID id = UUID.fromString((String) accepted.get("id"));

        // no reply: the timeout job re-sends the same command by itself
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(100)).until(() ->
                recordsWith(id, "CreditAccount.v1").size() >= 2);
        List<ConsumerRecord<String, String>> credits = recordsWith(id, "CreditAccount.v1");
        assertThat(credits.stream().map(ConsumerRecord::value).distinct()).hasSize(1);
        assertThat(credits.stream().map(r -> KafkaTestConsumer.headers(r).get("messageId")).distinct())
                .hasSize(credits.size());

        // the credit is confirmed: the collection job starts installment 1 on its due date, with nobody calling it
        UUID disbursement = UUID.nameUUIDFromBytes((id + ":disbursement").getBytes(StandardCharsets.UTF_8));
        String reply = "{\"operationId\":\"" + disbursement + "\",\"sagaId\":\"" + id + "\",\"accountNumber\":\""
                + account + "\",\"amount\":\"10000.00\",\"balanceAfter\":\"10000.00\"}";
        KafkaTestProducer.send(broker, "loans.replies", id.toString(), reply,
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), "AccountCredited.v1", "c"));
        UUID firstAttempt = UUID.nameUUIDFromBytes((id + ":installment:1:attempt:1").getBytes(StandardCharsets.UTF_8));
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(100)).until(() ->
                recordsWith(id, "DebitAccount.v1").stream().anyMatch(r -> r.value().contains(firstAttempt.toString())));
        assertThat(jdbc.queryForObject("select status from loan where id = ?", String.class, id)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("select attempts from loan_installment where loan_id = ? and number = 1",
                Integer.class, id)).isEqualTo(1);
    }

    private List<ConsumerRecord<String, String>> recordsWith(UUID id, String type) {
        return commands.poll().stream().filter(r -> r.value() != null && r.value().contains(id.toString()))
                .filter(r -> type.equals(KafkaTestConsumer.headers(r).get("messageType"))).toList();
    }
}
