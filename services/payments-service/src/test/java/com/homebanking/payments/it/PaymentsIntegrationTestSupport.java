package com.homebanking.payments.it;

import com.homebanking.payments.application.port.in.PaymentTimeoutUseCase;
import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * One cached Spring context for the payments-service integration tests: REST through MockMvc, an embedded broker, the
 * outbox relay running as in production, a controllable Clock and the timeout job OFF (the tests call the use case).
 * accounts-service is simulated by producing AccountOpened.v1 on accounts.events and replies on payments.replies.
 * Test properties: timeout(1)=10s, timeout(2)=20s, timeout(3..)=30s; 4 attempts.
 */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestClockConfig.class)
@EmbeddedKafka(partitions = 3,
        topics = {"accounts.events", "accounts.commands", "payments.replies", "accounts.events-dlt",
                "payments.replies-dlt"},
        brokerProperties = {"group.initial.rebalance.delay.ms=0", "offsets.topic.num.partitions=1"})
abstract class PaymentsIntegrationTestSupport {

    static final Duration TIMEOUT = Duration.ofSeconds(90);
    static final String ACCOUNTS_EVENTS = "accounts.events";
    static final String COMMANDS = "accounts.commands";
    static final String REPLIES = "payments.replies";
    static final String REPLIES_DLT = "payments.replies-dlt";
    static final String EVENTS_DLT = "accounts.events-dlt";
    static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    EmbeddedKafkaBroker broker;
    @Autowired
    MutableClock clock;
    @Autowired
    PaymentTimeoutUseCase timeouts;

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

    // ---------------------------------------------------------------- fixtures

    /** A payment under test. */
    record Pay(UUID id, UUID owner, String account, String corr) {
    }

    static String newAccountNumber() {
        return String.format("%010d", ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_999_999_999L));
    }

    String openAccount(UUID owner, String currency) {
        String number = newAccountNumber();
        sendAccountOpened(UUID.randomUUID().toString(), number, owner, currency);
        await().atMost(TIMEOUT).until(() ->
                jdbc.queryForObject("select count(*) from account_replica where account_number = ?",
                        Integer.class, number) == 1);
        return number;
    }

    void sendAccountOpened(String messageId, String number, UUID owner, String currency) {
        String json = "{\"accountNumber\":\"" + number + "\",\"ownerId\":\"" + owner
                + "\",\"type\":\"CAJA_AHORRO\",\"currency\":\"" + currency + "\",\"openedAt\":\"2026-12-09T10:00:00Z\"}";
        KafkaTestProducer.send(broker, ACCOUNTS_EVENTS, number, json,
                KafkaTestProducer.envelope(messageId, "AccountOpened.v1", "corr-open-" + number));
    }

    /** ARS 15000.00 to northern-electric, waits for the debit command. */
    Pay newPayment(KafkaTestConsumer commands) throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        String corr = UUID.randomUUID().toString();
        MvcResult result = postPayment(owner, corr,
                paymentBody(account, "northern-electric", "00123456", "\"15000.00\""));
        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        Pay pay = new Pay(UUID.fromString((String) body(result).get("id")), owner, account, corr);
        awaitCommands(commands, pay, 1);
        return pay;
    }

    // ---------------------------------------------------------------- REST helpers

    static String paymentBody(String account, String billerId, String reference, String amountLiteral) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"accountNumber\":\"").append(account).append("\"");
        if (billerId != null) {
            sb.append(",\"billerId\":\"").append(billerId).append("\"");
        }
        if (reference != null) {
            sb.append(",\"customerReference\":\"").append(reference).append("\"");
        }
        if (amountLiteral != null) {
            sb.append(",\"amount\":").append(amountLiteral);
        }
        return sb.append("}").toString();
    }

    MvcResult postPayment(UUID user, String corr, String body) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/payments").contentType(MediaType.APPLICATION_JSON)
                .content(body);
        if (user != null) {
            request.header("X-User-Id", user.toString());
        }
        if (corr != null) {
            request.header("X-Correlation-Id", corr);
        }
        return mvc.perform(request).andReturn();
    }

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
    static Map<String, Object> json(String text) {
        return JSON.readValue(text, Map.class);
    }

    Map<String, Object> detail(Pay pay) throws Exception {
        return body(getJson("/api/payments/" + pay.id(), pay.owner()));
    }

    // ---------------------------------------------------------------- DB helpers

    int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }

    String status(UUID id) {
        return jdbc.queryForObject("select status from payment where id = ?", String.class, id);
    }

    String attentionReason(UUID id) {
        return jdbc.queryForObject("select attention_reason from payment where id = ?", String.class, id);
    }

    int stepAttempts(UUID id) {
        return jdbc.queryForObject("select step_attempts from payment where id = ?", Integer.class, id);
    }

    Object nextTimeoutAt(UUID id) {
        return jdbc.queryForObject("select next_timeout_at from payment where id = ?", Object.class, id);
    }

    void awaitStatus(UUID id, String status) {
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(50)).untilAsserted(() ->
                assertThat(status(id)).isEqualTo(status));
    }

    void awaitOutboxDrained() {
        await().atMost(TIMEOUT).until(() ->
                jdbc.queryForObject("select count(*) from outbox_message where published_at is null",
                        Integer.class) == 0);
    }

    void awaitProcessed(String messageId) {
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(50)).until(() ->
                jdbc.queryForObject("select count(*) from processed_message where message_id = ?", Integer.class,
                        messageId) == 1);
    }

    int debitCommands(UUID id) {
        return jdbc.queryForObject("select count(*) from outbox_message where message_type = ? and payload like ?",
                Integer.class, "DebitAccount.v1", "%" + op(id) + "%");
    }

    int outboxRows() {
        return count("outbox_message");
    }

    // ---------------------------------------------------------------- replies (simulating accounts-service)

    static UUID op(UUID paymentId) {
        return UUID.nameUUIDFromBytes((paymentId + ":debit").getBytes(StandardCharsets.UTF_8));
    }

    static String replyJson(String type, UUID operationId, UUID sagaId, String account, String reason) {
        String common = "{\"operationId\":\"" + operationId + "\",\"sagaId\":\"" + sagaId
                + "\",\"accountNumber\":\"" + account + "\"";
        if (type.endsWith("Rejected")) {
            return common + ",\"reason\":\"" + reason + "\"}";
        }
        return common + ",\"amount\":\"100.00\",\"balanceAfter\":\"900.00\"}";
    }

    String reply(Pay pay, String type, String reason) {
        String messageId = UUID.randomUUID().toString();
        replyWithMessageId(pay, messageId, type, reason);
        return messageId;
    }

    void replyWithMessageId(Pay pay, String messageId, String type, String reason) {
        KafkaTestProducer.send(broker, REPLIES, pay.id().toString(),
                replyJson(type, op(pay.id()), pay.id(), pay.account(), reason),
                KafkaTestProducer.envelope(messageId, type + ".v1", pay.corr()));
    }

    String replyAndAwait(Pay pay, String type, String reason) {
        String messageId = reply(pay, type, reason);
        awaitProcessed(messageId);
        return messageId;
    }

    // ---------------------------------------------------------------- produced messages

    List<ConsumerRecord<String, String>> recordsOf(KafkaTestConsumer consumer, Pay pay) {
        return consumer.poll().stream().filter(r -> r.value() != null && r.value().contains(pay.id().toString()))
                .filter(r -> "DebitAccount.v1".equals(KafkaTestConsumer.headers(r).get("messageType"))).toList();
    }

    List<ConsumerRecord<String, String>> awaitCommands(KafkaTestConsumer commands, Pay pay, int count) {
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(50)).until(() ->
                recordsOf(commands, pay).size() >= count);
        return recordsOf(commands, pay);
    }

    List<ConsumerRecord<String, String>> settledRecords(KafkaTestConsumer consumer, Pay pay) {
        awaitOutboxDrained();
        consumer.drainToEnd();
        return recordsOf(consumer, pay);
    }

    static String messageId(ConsumerRecord<String, String> record) {
        return KafkaTestConsumer.headers(record).get("messageId");
    }

    void assertNothingInDlt(KafkaTestConsumer dlt, Pay pay) {
        dlt.drainToEnd();
        assertThat(dlt.records()).noneMatch(r -> pay.id().toString().equals(r.key()));
    }
}
