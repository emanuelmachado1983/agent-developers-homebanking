package com.homebanking.cards.it;

import com.homebanking.cards.application.port.in.CardPaymentTimeoutUseCase;
import com.homebanking.cards.application.port.in.StatementClosingUseCase;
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

import java.math.BigDecimal;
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
 * One cached Spring context for the cards-service integration tests: REST through MockMvc, an embedded broker, the
 * outbox relay running as in production, a controllable Clock and both jobs OFF (the tests call the use cases).
 * accounts-service is simulated by producing AccountOpened.v1 on accounts.events and replies on cards.replies.
 * Test properties: day-length 1h (a statement closes 30 hours after the card is issued and every 30 hours after,
 * due 10 hours after closing), limit 500000.00, saga timeout(1)=10s, timeout(2)=20s, timeout(3..)=30s, 4 attempts.
 * The clock is shared and only moves forward: every test works relative to the issue date of its own card.
 */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestClockConfig.class)
@EmbeddedKafka(partitions = 3,
        topics = {"accounts.events", "accounts.commands", "cards.replies", "accounts.events-dlt",
                "cards.replies-dlt"},
        brokerProperties = {"group.initial.rebalance.delay.ms=0", "offsets.topic.num.partitions=1"})
abstract class CardsIntegrationTestSupport {

    static final Duration TIMEOUT = Duration.ofSeconds(90);
    static final String ACCOUNTS_EVENTS = "accounts.events";
    static final String COMMANDS = "accounts.commands";
    static final String REPLIES = "cards.replies";
    static final String REPLIES_DLT = "cards.replies-dlt";
    static final String EVENTS_DLT = "accounts.events-dlt";
    static final String DEBIT = "DebitAccount.v1";
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Duration HOUR = Duration.ofHours(1);
    static final Duration CYCLE = Duration.ofHours(30);
    static final Duration DUE = Duration.ofHours(10);

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    EmbeddedKafkaBroker broker;
    @Autowired
    MutableClock clock;
    @Autowired
    CardPaymentTimeoutUseCase timeouts;
    @Autowired
    StatementClosingUseCase closing;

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

    /** A card under test: its owner, the ARS account of the owner and the issue date. */
    record CardRef(UUID id, UUID owner, String account, Instant issuedAt) {
        Instant closingAt(int number) {
            return issuedAt.plus(CYCLE.multipliedBy(number));
        }

        Instant dueAt(int number) {
            return closingAt(number).plus(DUE);
        }
    }

    /** A card payment under test. */
    record Pay(UUID id, CardRef card, String account, String corr) {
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

    /** A new user with an ARS account and a card. */
    CardRef newCard() throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        return requestCard(owner, account);
    }

    CardRef requestCard(UUID owner, String account) throws Exception {
        MvcResult result = postJson("/api/cards", owner, null);
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        Map<String, Object> body = body(result);
        return new CardRef(UUID.fromString((String) body.get("id")), owner, account,
                Instant.parse((String) body.get("issuedAt")));
    }

    // ---------------------------------------------------------------- REST helpers

    MvcResult postJson(String path, UUID user, String body) throws Exception {
        MockHttpServletRequestBuilder request = post(path);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        if (user != null) {
            request.header("X-User-Id", user.toString());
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

    static int status(MvcResult result) {
        return result.getResponse().getStatus();
    }

    static String errorCode(MvcResult result) throws Exception {
        return (String) body(result).get("errorCode");
    }

    static String purchaseBody(String merchantId, String amountLiteral, String installmentsLiteral) {
        StringBuilder sb = new StringBuilder("{");
        String sep = "";
        if (merchantId != null) {
            sb.append("\"merchantId\":\"").append(merchantId).append("\"");
            sep = ",";
        }
        if (amountLiteral != null) {
            sb.append(sep).append("\"amount\":").append(amountLiteral);
            sep = ",";
        }
        if (installmentsLiteral != null) {
            sb.append(sep).append("\"installments\":").append(installmentsLiteral);
        }
        return sb.append("}").toString();
    }

    static String paymentBody(String account, String amountLiteral) {
        StringBuilder sb = new StringBuilder("{");
        String sep = "";
        if (account != null) {
            sb.append("\"accountNumber\":\"").append(account).append("\"");
            sep = ",";
        }
        if (amountLiteral != null) {
            sb.append(sep).append("\"amount\":").append(amountLiteral);
        }
        return sb.append("}").toString();
    }

    /** POST a purchase as the owner of the card. */
    MvcResult purchase(CardRef card, String merchantId, String amount, int installments) throws Exception {
        return postJson("/api/cards/" + card.id() + "/purchases", card.owner(),
                purchaseBody(merchantId, "\"" + amount + "\"", String.valueOf(installments)));
    }

    /** A purchase that must be accepted (201). */
    Map<String, Object> buy(CardRef card, String amount, int installments) throws Exception {
        MvcResult result = purchase(card, "urban-market", amount, installments);
        assertThat(status(result)).as(result.getResponse().getContentAsString()).isEqualTo(201);
        return body(result);
    }

    MvcResult postPayment(CardRef card, UUID user, String corr, String body) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/cards/" + card.id() + "/payments")
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (user != null) {
            request.header("X-User-Id", user.toString());
        }
        if (corr != null) {
            request.header("X-Correlation-Id", corr);
        }
        return mvc.perform(request).andReturn();
    }

    /** A payment that must be accepted (202): PENDING, from the card owner's own ARS account. */
    Pay startPayment(CardRef card, String amount) throws Exception {
        return startPayment(card, card.account(), amount);
    }

    Pay startPayment(CardRef card, String account, String amount) throws Exception {
        String corr = UUID.randomUUID().toString();
        MvcResult result = postPayment(card, card.owner(), corr, paymentBody(account, "\"" + amount + "\""));
        assertThat(status(result)).as(result.getResponse().getContentAsString()).isEqualTo(202);
        return new Pay(UUID.fromString((String) body(result).get("id")), card, account, corr);
    }

    /** Starts a payment and completes it with AccountDebited: the debt goes down. */
    Pay payNow(CardRef card, String amount) throws Exception {
        Pay pay = startPayment(card, amount);
        replyAndAwait(pay, "AccountDebited", null);
        assertThat(paymentStatus(pay.id())).isEqualTo("COMPLETED");
        return pay;
    }

    Map<String, Object> card(CardRef card) throws Exception {
        MvcResult result = getJson("/api/cards/" + card.id(), card.owner());
        assertThat(status(result)).isEqualTo(200);
        return body(result);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> lastStatement(Map<String, Object> card) {
        return (Map<String, Object>) card.get("lastStatement");
    }

    Map<String, Object> statement(CardRef card, int number) throws Exception {
        MvcResult result = getJson("/api/cards/" + card.id() + "/statements/" + number, card.owner());
        assertThat(status(result)).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return body(result);
    }

    Map<String, Object> paymentView(Pay pay) throws Exception {
        MvcResult result = getJson("/api/cards/" + pay.card().id() + "/payments/" + pay.id(), pay.card().owner());
        assertThat(status(result)).isEqualTo(200);
        return body(result);
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> content(Map<String, Object> page) {
        return (List<Map<String, Object>>) page.get("content");
    }

    static BigDecimal money(Object value) {
        return new BigDecimal((String) value);
    }

    /** debt == unbilled installments + outstanding of the last statement (SPEC-016 invariant). */
    void assertDebtInvariant(CardRef card) throws Exception {
        Map<String, Object> view = card(card);
        BigDecimal outstanding = lastStatement(view) == null ? BigDecimal.ZERO
                : money(lastStatement(view).get("outstanding"));
        assertThat(money(view.get("debt"))).as("debt = unbilled + outstanding")
                .isEqualByComparingTo(money(view.get("unbilledAmount")).add(outstanding));
        assertThat(money(view.get("availableCredit"))).isEqualByComparingTo(
                money(view.get("creditLimit")).subtract(money(view.get("debt"))).max(BigDecimal.ZERO));
    }

    // ---------------------------------------------------------------- the clock and the job

    /** Moves the clock forward to {@code when} (never back). */
    void clockAt(Instant when) {
        if (when.isAfter(clock.instant())) {
            clock.set(when);
        }
    }

    /** Moves the clock to {@code when} and runs the closing job once. */
    void closeAt(Instant when) {
        clockAt(when);
        closing.closeDueStatements();
    }

    int statementsOf(CardRef card) {
        return jdbc.queryForObject("select count(*) from statement where card_id = ?", Integer.class, card.id());
    }

    // ---------------------------------------------------------------- DB helpers

    int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }

    String paymentStatus(UUID id) {
        return jdbc.queryForObject("select status from card_payment where id = ?", String.class, id);
    }

    String attentionReason(UUID id) {
        return jdbc.queryForObject("select attention_reason from card_payment where id = ?", String.class, id);
    }

    int stepAttempts(UUID id) {
        return jdbc.queryForObject("select step_attempts from card_payment where id = ?", Integer.class, id);
    }

    Object nextTimeoutAt(UUID id) {
        return jdbc.queryForObject("select next_timeout_at from card_payment where id = ?", Object.class, id);
    }

    BigDecimal debtInDb(CardRef card) {
        return jdbc.queryForObject("select debt from card where id = ?", BigDecimal.class, card.id());
    }

    void awaitPaymentStatus(UUID id, String status) {
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(50)).untilAsserted(() ->
                assertThat(paymentStatus(id)).isEqualTo(status));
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

    int debitCommands(UUID paymentId) {
        return jdbc.queryForObject("select count(*) from outbox_message where message_type = ? and payload like ?",
                Integer.class, DEBIT, "%" + op(paymentId) + "%");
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
                .filter(r -> DEBIT.equals(KafkaTestConsumer.headers(r).get("messageType"))).toList();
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

    /** The error body without the {@code instance} (the request path, which legitimately differs). */
    static Map<String, Object> errorBody(MvcResult result) throws Exception {
        Map<String, Object> copy = new java.util.LinkedHashMap<>(body(result));
        copy.remove("instance");
        return copy;
    }
}
