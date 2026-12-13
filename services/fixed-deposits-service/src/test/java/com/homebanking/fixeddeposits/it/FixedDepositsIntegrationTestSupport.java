package com.homebanking.fixeddeposits.it;

import com.homebanking.fixeddeposits.application.port.in.FixedDepositTimeoutUseCase;
import com.homebanking.fixeddeposits.application.port.in.MaturityUseCase;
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
import java.time.Instant;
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
 * One cached Spring context for the fixed-deposits-service integration tests: REST through MockMvc, an embedded
 * broker, the outbox relay running as in production, a controllable Clock and both jobs OFF (the tests call the use
 * cases). accounts-service is simulated by producing AccountOpened.v1 on accounts.events and replies on
 * fixed-deposits.replies. Test properties: day-length 1h; timeout(1)=10s, timeout(2)=20s, timeout(3..)=30s; 4 attempts.
 */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestClockConfig.class)
@EmbeddedKafka(partitions = 3,
        topics = {"accounts.events", "accounts.commands", "fixed-deposits.replies", "accounts.events-dlt",
                "fixed-deposits.replies-dlt"},
        brokerProperties = {"group.initial.rebalance.delay.ms=0", "offsets.topic.num.partitions=1"})
abstract class FixedDepositsIntegrationTestSupport {

    static final Duration TIMEOUT = Duration.ofSeconds(90);
    static final Duration DAY = Duration.ofHours(1);
    static final Duration FIRST = Duration.ofSeconds(10);
    static final String ACCOUNTS_EVENTS = "accounts.events";
    static final String COMMANDS = "accounts.commands";
    static final String REPLIES = "fixed-deposits.replies";
    static final String REPLIES_DLT = "fixed-deposits.replies-dlt";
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
    MaturityUseCase maturity;
    @Autowired
    FixedDepositTimeoutUseCase timeouts;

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

    /** A deposit under test. */
    record Dep(UUID id, UUID owner, String account, String corr) {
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

    /** ARS 100000.00 for 30 days (rate 29.00, interest 2383.56, payout 102383.56), waits for the debit command. */
    Dep newDeposit(KafkaTestConsumer commands) throws Exception {
        return newDeposit(commands, "ARS", "100000.00", 30);
    }

    Dep newDeposit(KafkaTestConsumer commands, String currency, String amount, int term) throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, currency);
        String corr = UUID.randomUUID().toString();
        MvcResult result = postDeposit(owner, corr, depositBody(account, "\"" + amount + "\"", term));
        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        Dep dep = new Dep(UUID.fromString((String) body(result).get("id")), owner, account, corr);
        awaitCommands(commands, dep, "DebitAccount.v1", 1);
        return dep;
    }

    // ---------------------------------------------------------------- REST helpers

    static String depositBody(String account, String amountLiteral, Object term) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"accountNumber\":\"").append(account).append("\"");
        if (amountLiteral != null) {
            sb.append(",\"amount\":").append(amountLiteral);
        }
        if (term != null) {
            sb.append(",\"termDays\":").append(term);
        }
        return sb.append("}").toString();
    }

    MvcResult postDeposit(UUID user, String corr, String body) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/fixed-deposits").contentType(MediaType.APPLICATION_JSON)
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

    Map<String, Object> detail(Dep dep) throws Exception {
        return body(getJson("/api/fixed-deposits/" + dep.id(), dep.owner()));
    }

    // ---------------------------------------------------------------- DB helpers

    int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }

    String status(UUID id) {
        return jdbc.queryForObject("select status from fixed_deposit where id = ?", String.class, id);
    }

    String attentionReason(UUID id) {
        return jdbc.queryForObject("select attention_reason from fixed_deposit where id = ?", String.class, id);
    }

    int stepAttempts(UUID id) {
        return jdbc.queryForObject("select step_attempts from fixed_deposit where id = ?", Integer.class, id);
    }

    Object nextTimeoutAt(UUID id) {
        return jdbc.queryForObject("select next_timeout_at from fixed_deposit where id = ?", Object.class, id);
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

    /** Outbox rows (written in the same transaction as the state) of a type whose payload mentions the operationId. */
    int outboxCommands(String messageType, UUID operationId) {
        return jdbc.queryForObject("select count(*) from outbox_message where message_type = ? and payload like ?",
                Integer.class, messageType, "%" + operationId + "%");
    }

    int debitCommands(UUID id) {
        return outboxCommands("DebitAccount.v1", op(id, "debit"));
    }

    int payoutCommands(UUID id) {
        return outboxCommands("CreditAccount.v1", op(id, "payout"));
    }

    // ---------------------------------------------------------------- replies (simulating accounts-service)

    static UUID op(UUID depositId, String step) {
        return UUID.nameUUIDFromBytes((depositId + ":" + step).getBytes(StandardCharsets.UTF_8));
    }

    static String replyJson(String type, UUID operationId, UUID sagaId, String account, String reason) {
        String common = "{\"operationId\":\"" + operationId + "\",\"sagaId\":\"" + sagaId
                + "\",\"accountNumber\":\"" + account + "\"";
        if (type.endsWith("Rejected")) {
            return common + ",\"reason\":\"" + reason + "\"}";
        }
        return common + ",\"amount\":\"100.00\",\"balanceAfter\":\"900.00\"}";
    }

    String reply(Dep dep, String type, String step, String reason) {
        String messageId = UUID.randomUUID().toString();
        replyWithMessageId(dep, messageId, type, step, reason);
        return messageId;
    }

    void replyWithMessageId(Dep dep, String messageId, String type, String step, String reason) {
        KafkaTestProducer.send(broker, REPLIES, dep.id().toString(),
                replyJson(type, op(dep.id(), step), dep.id(), dep.account(), reason),
                KafkaTestProducer.envelope(messageId, type + ".v1", dep.corr()));
    }

    String replyAndAwait(Dep dep, String type, String step, String reason) {
        String messageId = reply(dep, type, step, reason);
        awaitProcessed(messageId);
        return messageId;
    }

    /** PENDING -> ACTIVE through the debit reply. */
    void toActive(Dep dep) {
        replyAndAwait(dep, "AccountDebited", "debit", null);
        assertThat(status(dep.id())).isEqualTo("ACTIVE");
    }

    /** ACTIVE -> MATURING: the clock moves to the maturity and the job runs; waits for the payout command. */
    void toMaturing(KafkaTestConsumer commands, Dep dep) {
        toActive(dep);
        clock.advance(DAY.multipliedBy(30));
        assertThat(maturity.payMaturedDeposits()).isGreaterThanOrEqualTo(1);
        assertThat(status(dep.id())).isEqualTo("MATURING");
        awaitCommands(commands, dep, "CreditAccount.v1", 1);
    }

    // ---------------------------------------------------------------- produced messages

    List<ConsumerRecord<String, String>> recordsOf(KafkaTestConsumer consumer, Dep dep, String messageType) {
        return consumer.poll().stream().filter(r -> r.value() != null && r.value().contains(dep.id().toString()))
                .filter(r -> messageType.equals(KafkaTestConsumer.headers(r).get("messageType"))).toList();
    }

    List<ConsumerRecord<String, String>> awaitCommands(KafkaTestConsumer commands, Dep dep, String type, int count) {
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(50)).until(() ->
                recordsOf(commands, dep, type).size() >= count);
        return recordsOf(commands, dep, type);
    }

    List<ConsumerRecord<String, String>> settledRecords(KafkaTestConsumer consumer, Dep dep, String type) {
        awaitOutboxDrained();
        consumer.drainToEnd();
        return recordsOf(consumer, dep, type);
    }

    static void assertEnvelope(ConsumerRecord<String, String> record, String type, String correlationId,
                               String causationId, String replyTo) {
        Map<String, String> headers = KafkaTestConsumer.headers(record);
        assertThat(UUID.fromString(headers.get("messageId"))).isNotNull();
        assertThat(headers.get("messageType")).isEqualTo(type);
        assertThat(headers.get("correlationId")).isEqualTo(correlationId);
        assertThat(headers.get("causationId")).isNotBlank();
        if (causationId != null) {
            assertThat(headers.get("causationId")).isEqualTo(causationId);
        }
        assertThat(Instant.parse(headers.get("occurredAt"))).isNotNull();
        assertThat(headers.get("replyTo")).isEqualTo(replyTo);
    }

    static String messageId(ConsumerRecord<String, String> record) {
        return KafkaTestConsumer.headers(record).get("messageId");
    }

    void assertNothingInDlt(KafkaTestConsumer dlt, Dep dep) {
        dlt.drainToEnd();
        assertThat(dlt.records()).noneMatch(r -> dep.id().toString().equals(r.key()));
    }
}
