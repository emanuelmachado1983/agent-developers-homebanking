package com.homebanking.transfers.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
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
 * One cached Spring context for the transfers-service integration tests: REST through MockMvc, an embedded broker,
 * the outbox relay running as in production. accounts-service is simulated by producing AccountOpened.v1 on
 * accounts.events and replies on transfers.replies. No test is {@code @Transactional}.
 */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 3,
        topics = {"accounts.events", "accounts.commands", "transfers.replies", "transfers.events",
                "accounts.events-dlt", "transfers.replies-dlt"},
        brokerProperties = {"group.initial.rebalance.delay.ms=0", "offsets.topic.num.partitions=1"})
abstract class TransfersIntegrationTestSupport {

    static final Duration TIMEOUT = Duration.ofSeconds(90);
    static final String ACCOUNTS_EVENTS = "accounts.events";
    static final String COMMANDS = "accounts.commands";
    static final String REPLIES = "transfers.replies";
    static final String REPLIES_DLT = "transfers.replies-dlt";
    static final String EVENTS_DLT = "accounts.events-dlt";
    static final String TRANSFER_EVENTS = "transfers.events";
    static final JsonMapper JSON = JsonMapper.builder().build();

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

    // ---------------------------------------------------------------- fixtures

    /** A saga under test: two users, two ARS accounts, a correlation id and the transfer id. */
    record Saga(UUID id, UUID sender, UUID receiver, String source, String destination, String corr) {
    }

    static String newAccountNumber() {
        return String.format("%010d", ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_999_999_999L));
    }

    /** Simulates accounts-service opening an account: AccountOpened.v1, then waits for the replica row. */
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

    /** Creates a transfer of 100.00 ARS through the REST API and waits for the DebitAccount command. */
    Saga newSaga(KafkaTestConsumer commands) throws Exception {
        return newSaga(commands, "100.00");
    }

    Saga newSaga(KafkaTestConsumer commands, String amount) throws Exception {
        UUID sender = UUID.randomUUID();
        UUID receiver = UUID.randomUUID();
        String source = openAccount(sender, "ARS");
        String destination = openAccount(receiver, "ARS");
        String corr = UUID.randomUUID().toString();
        MvcResult result = postTransfer(sender, corr, transferBody(source, destination, "\"" + amount + "\"", "rent"));
        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        UUID id = UUID.fromString((String) body(result).get("id"));
        Saga saga = new Saga(id, sender, receiver, source, destination, corr);
        awaitCommands(commands, saga, "DebitAccount.v1", 1);
        return saga;
    }

    // ---------------------------------------------------------------- REST helpers

    static String transferBody(String source, String destination, String amountLiteral, String description) {
        StringBuilder sb = new StringBuilder("{\"sourceAccountNumber\":\"").append(source)
                .append("\",\"destinationAccountNumber\":\"").append(destination).append("\"");
        if (amountLiteral != null) {
            sb.append(",\"amount\":").append(amountLiteral);
        }
        if (description != null) {
            sb.append(",\"description\":\"").append(description).append("\"");
        }
        return sb.append("}").toString();
    }

    MvcResult postTransfer(UUID user, String corr, String body) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/transfers").contentType(MediaType.APPLICATION_JSON)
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

    // ---------------------------------------------------------------- DB helpers

    int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }

    String status(UUID id) {
        return jdbc.queryForObject("select status from transfer where id = ?", String.class, id);
    }

    String failureReason(UUID id) {
        return jdbc.queryForObject("select failure_reason from transfer where id = ?", String.class, id);
    }

    boolean compensated(UUID id) {
        return jdbc.queryForObject("select compensated from transfer where id = ?", Boolean.class, id);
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

    /** A reply is processed (applied or ignored) once its messageId is stored; a failed one is rolled back. */
    void awaitProcessed(String messageId) {
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(50)).until(() ->
                jdbc.queryForObject("select count(*) from processed_message where message_id = ?", Integer.class,
                        messageId) == 1);
    }

    // ---------------------------------------------------------------- replies (simulating accounts-service)

    static String replyJson(String type, UUID operationId, UUID sagaId, String account, String reason) {
        String common = "{\"operationId\":\"" + operationId + "\",\"sagaId\":\"" + sagaId
                + "\",\"accountNumber\":\"" + account + "\"";
        if (type.endsWith("Rejected")) {
            return common + ",\"reason\":\"" + reason + "\"}";
        }
        return common + ",\"amount\":\"100.00\",\"balanceAfter\":\"900.00\"}";
    }

    /** Sends a reply with a fresh messageId, keyed by sagaId, with the saga's correlation id. Returns the messageId. */
    String reply(Saga saga, String type, UUID operationId, String account, String reason) {
        String messageId = UUID.randomUUID().toString();
        replyWithMessageId(saga, messageId, type, operationId, account, reason);
        return messageId;
    }

    void replyWithMessageId(Saga saga, String messageId, String type, UUID operationId, String account,
                            String reason) {
        KafkaTestProducer.send(broker, REPLIES, saga.id().toString(),
                replyJson(type, operationId, saga.id(), account, reason),
                KafkaTestProducer.envelope(messageId, type + ".v1", saga.corr()));
    }

    static UUID op(UUID sagaId, String step) {
        return UUID.nameUUIDFromBytes((sagaId + ":" + step).getBytes(StandardCharsets.UTF_8));
    }

    /** Sends a reply and waits until it has been processed (applied or ignored). */
    String replyAndAwait(Saga saga, String type, String step, String reason) {
        String account = step.equals("credit") ? saga.destination() : saga.source();
        String messageId = reply(saga, type, op(saga.id(), step), account, reason);
        awaitProcessed(messageId);
        return messageId;
    }

    /** Drives the saga to DEBITED (waits for the CreditAccount command). Returns the debit reply messageId. */
    String toDebited(KafkaTestConsumer commands, Saga saga) {
        String messageId = reply(saga, "AccountDebited", op(saga.id(), "debit"), saga.source(), null);
        awaitStatus(saga.id(), "DEBITED");
        awaitCommands(commands, saga, "CreditAccount.v1", 1);
        return messageId;
    }

    /** Drives the saga to COMPENSATING (waits for the reversal command). Returns the credit-rejected messageId. */
    String toCompensating(KafkaTestConsumer commands, Saga saga) {
        toDebited(commands, saga);
        String messageId = reply(saga, "AccountCreditRejected", op(saga.id(), "credit"), saga.destination(),
                "ACCOUNT_NOT_FOUND");
        awaitStatus(saga.id(), "COMPENSATING");
        awaitCommands(commands, saga, "CreditAccount.v1", 2);
        return messageId;
    }

    // ---------------------------------------------------------------- produced messages

    /** Records on the consumer's topics whose payload or key mentions the saga (the broker is shared by tests). */
    List<ConsumerRecord<String, String>> recordsOf(KafkaTestConsumer consumer, Saga saga) {
        return consumer.poll().stream().filter(r -> r.value() != null && r.value().contains(saga.id().toString()))
                .toList();
    }

    List<ConsumerRecord<String, String>> recordsOf(KafkaTestConsumer consumer, Saga saga, String messageType) {
        return recordsOf(consumer, saga).stream()
                .filter(r -> messageType.equals(KafkaTestConsumer.headers(r).get("messageType"))).toList();
    }

    List<ConsumerRecord<String, String>> awaitCommands(KafkaTestConsumer commands, Saga saga, String type,
                                                       int count) {
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(50)).until(() ->
                recordsOf(commands, saga, type).size() >= count);
        return recordsOf(commands, saga, type);
    }

    /** After the outbox is drained and the topic read to its end: exactly this many messages of that type. */
    List<ConsumerRecord<String, String>> settledRecords(KafkaTestConsumer consumer, Saga saga, String type) {
        awaitOutboxDrained();
        consumer.drainToEnd();
        return recordsOf(consumer, saga, type);
    }

    /** Asserts the envelope headers of docs/EVENTS.md. {@code replyTo == null} means "not a command". */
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
        if (replyTo == null) {
            assertThat(headers).doesNotContainKey("replyTo");
        } else {
            assertThat(headers.get("replyTo")).isEqualTo(replyTo);
        }
    }
}
