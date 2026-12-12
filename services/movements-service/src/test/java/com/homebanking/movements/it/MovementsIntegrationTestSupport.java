package com.homebanking.movements.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * One cached context for the movements-service integration tests: REST through MockMvc and an embedded broker.
 * accounts-service and transfers-service are simulated by producing their events (docs/EVENTS.md) with the full
 * envelope. Every test uses fresh random users and account numbers, so tests do not see each other's rows.
 * No test is {@code @Transactional}.
 */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 3,
        topics = {"accounts.events", "transfers.events", "accounts.commands", "transfers.replies",
                "accounts.events-dlt", "transfers.events-dlt"},
        brokerProperties = {"group.initial.rebalance.delay.ms=0", "offsets.topic.num.partitions=1"})
abstract class MovementsIntegrationTestSupport {

    static final Duration TIMEOUT = Duration.ofSeconds(90);
    static final String ACCOUNTS_EVENTS = "accounts.events";
    static final String TRANSFERS_EVENTS = "transfers.events";
    static final String ACCOUNTS_DLT = "accounts.events-dlt";
    static final String TRANSFERS_DLT = "transfers.events-dlt";
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Instant BASE = Instant.parse("2026-12-12T10:00:00Z");

    /** Every messageId this test JVM ever produced: anything else on a topic was published by the service. */
    static final Set<String> PRODUCED_MESSAGE_IDS = ConcurrentHashMap.newKeySet();

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    EmbeddedKafkaBroker broker;

    private final List<KafkaTestConsumer> consumers = new ArrayList<>();

    @AfterEach
    void closeConsumers() {
        consumers.forEach(KafkaTestConsumer::close);
        consumers.clear();
    }

    KafkaTestConsumer consumer(String... topics) {
        KafkaTestConsumer consumer = KafkaTestConsumer.forTopics(broker, topics);
        consumers.add(consumer);
        return consumer;
    }

    // ---------------------------------------------------------------- ids

    static String newAccountNumber() {
        return String.format("%010d", ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_999_999_999L));
    }

    static String msgId() {
        return UUID.randomUUID().toString();
    }

    // ---------------------------------------------------------------- producing (simulated services)

    static String accountOpenedJson(String number, UUID owner, String type, String currency, Instant openedAt) {
        return "{\"accountNumber\":\"" + number + "\",\"ownerId\":\"" + owner + "\",\"type\":\"" + type
                + "\",\"currency\":\"" + currency + "\",\"openedAt\":\"" + openedAt + "\"}";
    }

    static String ledgerJson(UUID entryId, String number, UUID owner, String entryType, String amount,
                             String currency, String balanceAfter, String description, String reference,
                             Instant recordedAt) {
        return "{\"entryId\":\"" + entryId + "\",\"accountNumber\":\"" + number + "\",\"ownerId\":\"" + owner
                + "\",\"entryType\":\"" + entryType + "\",\"amount\":" + quoted(amount) + ",\"currency\":\""
                + currency + "\",\"balanceAfter\":" + quoted(balanceAfter) + ",\"description\":"
                + quoted(description) + ",\"reference\":" + quoted(reference) + ",\"recordedAt\":\""
                + recordedAt + "\"}";
    }

    static String transferCompletedJson(UUID transferId, String source, String destination, String amount,
                                        String currency, Instant at) {
        return "{\"transferId\":\"" + transferId + "\",\"sourceAccountNumber\":\"" + source
                + "\",\"destinationAccountNumber\":\"" + destination + "\",\"amount\":\"" + amount
                + "\",\"currency\":\"" + currency + "\",\"completedAt\":\"" + at + "\"}";
    }

    static String transferFailedJson(UUID transferId, String source, String destination, String amount,
                                     String currency, String reason, boolean compensated, Instant at) {
        return "{\"transferId\":\"" + transferId + "\",\"sourceAccountNumber\":\"" + source
                + "\",\"destinationAccountNumber\":\"" + destination + "\",\"amount\":\"" + amount
                + "\",\"currency\":\"" + currency + "\",\"reason\":\"" + reason + "\",\"compensated\":"
                + compensated + ",\"failedAt\":\"" + at + "\"}";
    }

    private static String quoted(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    /** Sends with a given messageId. Returns the messageId. */
    String send(String topic, String key, String json, String messageId, String type) {
        PRODUCED_MESSAGE_IDS.add(messageId);
        KafkaTestProducer.send(broker, topic, key, json, KafkaTestProducer.envelope(messageId, type, "corr-" + key));
        return messageId;
    }

    String openAccount(String number, UUID owner, String type, String currency) {
        return send(ACCOUNTS_EVENTS, number, accountOpenedJson(number, owner, type, currency, BASE.minusSeconds(3600)),
                msgId(), "AccountOpened.v1");
    }

    /** One LedgerEntryRecorded.v1; returns its messageId. */
    String ledger(UUID entryId, String number, UUID owner, String entryType, String amount, String currency,
                  String balanceAfter, String description, String reference, Instant recordedAt) {
        return send(ACCOUNTS_EVENTS, number,
                ledgerJson(entryId, number, owner, entryType, amount, currency, balanceAfter, description, reference,
                        recordedAt),
                msgId(), "LedgerEntryRecorded.v1");
    }

    String deposit(String number, UUID owner, String amount, String balanceAfter, Instant at) {
        return ledger(UUID.randomUUID(), number, owner, "DEPOSIT", amount, "ARS", balanceAfter, null, null, at);
    }

    String completed(UUID transferId, String source, String destination, String amount, String currency) {
        return send(TRANSFERS_EVENTS, transferId.toString(),
                transferCompletedJson(transferId, source, destination, amount, currency, BASE),
                msgId(), "TransferCompleted.v1");
    }

    String failed(UUID transferId, String source, String destination, String amount, String currency,
                  boolean compensated) {
        return send(TRANSFERS_EVENTS, transferId.toString(),
                transferFailedJson(transferId, source, destination, amount, currency, "INSUFFICIENT_FUNDS or other",
                        compensated, BASE),
                msgId(), "TransferFailed.v1");
    }

    /** A message is processed (applied or ignored) once its messageId is stored; a failed one is rolled back. */
    void awaitProcessed(String... messageIds) {
        for (String messageId : messageIds) {
            await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(50)).until(() ->
                    jdbc.queryForObject("select count(*) from processed_message where message_id = ?",
                            Integer.class, messageId) == 1);
        }
    }

    // ---------------------------------------------------------------- REST

    MvcResult getJson(String path, UUID user) throws Exception {
        MockHttpServletRequestBuilder request = get(path);
        if (user != null) {
            request.header("X-User-Id", user.toString());
        }
        return mvc.perform(request).andReturn();
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> body(MvcResult result) throws Exception {
        return JSON.readValue(result.getResponse().getContentAsString(), Map.class);
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> content(Map<String, Object> page) {
        return (List<Map<String, Object>>) page.get("content");
    }

    Map<String, Object> list(UUID user, String query) throws Exception {
        MvcResult r = getJson("/api/movements" + (query == null ? "" : "?" + query), user);
        org.assertj.core.api.Assertions.assertThat(r.getResponse().getStatus())
                .as(r.getResponse().getContentAsString()).isEqualTo(200);
        return body(r);
    }

    @SuppressWarnings("unchecked")
    List<Map<String, Object>> totals(UUID user, String query) throws Exception {
        MvcResult r = getJson("/api/movements/summary" + (query == null ? "" : "?" + query), user);
        org.assertj.core.api.Assertions.assertThat(r.getResponse().getStatus())
                .as(r.getResponse().getContentAsString()).isEqualTo(200);
        return (List<Map<String, Object>>) body(r).get("totals");
    }

    static Map<String, Object> byEntry(List<Map<String, Object>> content, UUID entryId) {
        return content.stream().filter(m -> entryId.toString().equals(m.get("entryId"))).findFirst()
                .orElseThrow(() -> new AssertionError("entry " + entryId + " not in " + content));
    }

    static BigDecimal dec(Object value) {
        return new BigDecimal((String) value);
    }

    int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }
}
