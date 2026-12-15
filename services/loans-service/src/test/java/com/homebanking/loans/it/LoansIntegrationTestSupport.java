package com.homebanking.loans.it;

import com.homebanking.loans.application.port.in.InstallmentCollectionUseCase;
import com.homebanking.loans.application.port.in.LoanTimeoutUseCase;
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
 * One cached Spring context for the loans-service integration tests: REST through MockMvc, an embedded broker, the
 * outbox relay running as in production, a controllable Clock and both jobs OFF (the tests call the use cases).
 * accounts-service is simulated by producing AccountOpened.v1 on accounts.events and replies on loans.replies.
 * Test properties: day-length 1h (installment k due 30 x k hours after the disbursement, retry after 1 hour),
 * saga timeout(1)=10s, timeout(2)=20s, timeout(3..)=30s, 4 attempts, the default offer table.
 */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestClockConfig.class)
@EmbeddedKafka(partitions = 3,
        topics = {"accounts.events", "accounts.commands", "loans.replies", "accounts.events-dlt",
                "loans.replies-dlt"},
        brokerProperties = {"group.initial.rebalance.delay.ms=0", "offsets.topic.num.partitions=1"})
abstract class LoansIntegrationTestSupport {

    static final Duration TIMEOUT = Duration.ofSeconds(90);
    static final String ACCOUNTS_EVENTS = "accounts.events";
    static final String COMMANDS = "accounts.commands";
    static final String REPLIES = "loans.replies";
    static final String REPLIES_DLT = "loans.replies-dlt";
    static final String EVENTS_DLT = "accounts.events-dlt";
    static final String DEBIT = "DebitAccount.v1";
    static final String CREDIT = "CreditAccount.v1";
    static final JsonMapper JSON = JsonMapper.builder().build();
    /** One "month" of the test configuration: 30 x day-length (1 hour). */
    static final Duration MONTH = Duration.ofHours(30);
    static final Duration DAY = Duration.ofHours(1);

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    EmbeddedKafkaBroker broker;
    @Autowired
    MutableClock clock;
    @Autowired
    LoanTimeoutUseCase timeouts;
    @Autowired
    InstallmentCollectionUseCase collection;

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

    /** A loan under test. */
    record LoanRef(UUID id, UUID owner, String account, String corr, int termMonths) {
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

    /** A PENDING loan of 100000.00 over 12 months; waits for the disbursement command. */
    LoanRef newLoan(KafkaTestConsumer commands) throws Exception {
        return newLoan(commands, "\"100000.00\"", 12);
    }

    LoanRef newLoan(KafkaTestConsumer commands, String amountLiteral, int term) throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        return newLoan(commands, owner, account, amountLiteral, term);
    }

    LoanRef newLoan(KafkaTestConsumer commands, UUID owner, String account, String amountLiteral, int term)
            throws Exception {
        String corr = UUID.randomUUID().toString();
        MvcResult result = postLoan(owner, corr, loanBody(account, amountLiteral, String.valueOf(term)));
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(202);
        LoanRef loan = new LoanRef(UUID.fromString((String) body(result).get("id")), owner, account, corr, term);
        awaitCommands(commands, loan, CREDIT, 1);
        return loan;
    }

    /** A loan that is ACTIVE: disbursement credited at the current clock time. */
    LoanRef activeLoan(KafkaTestConsumer commands) throws Exception {
        return activeLoan(commands, "\"100000.00\"", 12);
    }

    LoanRef activeLoan(KafkaTestConsumer commands, String amountLiteral, int term) throws Exception {
        LoanRef loan = newLoan(commands, amountLiteral, term);
        replyAndAwait(loan, disbursementOp(loan.id()), "AccountCredited", null);
        assertThat(status(loan.id())).isEqualTo("ACTIVE");
        return loan;
    }

    // ---------------------------------------------------------------- REST helpers

    static String loanBody(String account, String amountLiteral, String termLiteral) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"accountNumber\":\"").append(account).append("\"");
        if (amountLiteral != null) {
            sb.append(",\"amount\":").append(amountLiteral);
        }
        if (termLiteral != null) {
            sb.append(",\"termMonths\":").append(termLiteral);
        }
        return sb.append("}").toString();
    }

    MvcResult postLoan(UUID user, String corr, String body) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/loans").contentType(MediaType.APPLICATION_JSON)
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

    Map<String, Object> detail(LoanRef loan) throws Exception {
        MvcResult result = getJson("/api/loans/" + loan.id(), loan.owner());
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return body(result);
    }

    @SuppressWarnings("unchecked")
    static List<Map<String, Object>> installmentsOf(Map<String, Object> detail) {
        return (List<Map<String, Object>>) detail.get("installments");
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> installment(Map<String, Object> detail, int number) {
        return installmentsOf(detail).get(number - 1);
    }

    // ---------------------------------------------------------------- DB helpers

    int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }

    String status(UUID id) {
        return jdbc.queryForObject("select status from loan where id = ?", String.class, id);
    }

    String attentionReason(UUID id) {
        return jdbc.queryForObject("select attention_reason from loan where id = ?", String.class, id);
    }

    int stepAttempts(UUID id) {
        return jdbc.queryForObject("select step_attempts from loan where id = ?", Integer.class, id);
    }

    Object nextTimeoutAt(UUID id) {
        return jdbc.queryForObject("select next_timeout_at from loan where id = ?", Object.class, id);
    }

    String installmentStatus(UUID id, int number) {
        return jdbc.queryForObject("select status from loan_installment where loan_id = ? and number = ?",
                String.class, id, number);
    }

    int installmentAttempts(UUID id, int number) {
        return jdbc.queryForObject("select attempts from loan_installment where loan_id = ? and number = ?",
                Integer.class, id, number);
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

    /** Commands of one type in the outbox for this loan (a re-send counts again). */
    int outboxCommands(UUID loanId, String type) {
        return jdbc.queryForObject("select count(*) from outbox_message where message_type = ? and payload like ?",
                Integer.class, type, "%" + loanId + "%");
    }

    int outboxCommandsWithOperation(UUID operationId) {
        return jdbc.queryForObject("select count(*) from outbox_message where payload like ?", Integer.class,
                "%" + operationId + "%");
    }

    int outboxRows() {
        return count("outbox_message");
    }

    // ---------------------------------------------------------------- operation ids and replies

    static UUID op(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    static UUID disbursementOp(UUID loanId) {
        return op(loanId + ":disbursement");
    }

    static UUID installmentOp(UUID loanId, int number, int attempt) {
        return op(loanId + ":installment:" + number + ":attempt:" + attempt);
    }

    static String replyJson(String type, UUID operationId, UUID sagaId, String account, String reason) {
        String common = "{\"operationId\":\"" + operationId + "\",\"sagaId\":\"" + sagaId
                + "\",\"accountNumber\":\"" + account + "\"";
        if (type.endsWith("Rejected")) {
            return common + ",\"reason\":\"" + reason + "\"}";
        }
        return common + ",\"amount\":\"100.00\",\"balanceAfter\":\"900.00\"}";
    }

    String reply(LoanRef loan, UUID operationId, String type, String reason) {
        String messageId = UUID.randomUUID().toString();
        replyWithMessageId(loan, messageId, operationId, type, reason);
        return messageId;
    }

    void replyWithMessageId(LoanRef loan, String messageId, UUID operationId, String type, String reason) {
        KafkaTestProducer.send(broker, REPLIES, loan.id().toString(),
                replyJson(type, operationId, loan.id(), loan.account(), reason),
                KafkaTestProducer.envelope(messageId, type + ".v1", loan.corr()));
    }

    String replyAndAwait(LoanRef loan, UUID operationId, String type, String reason) {
        String messageId = reply(loan, operationId, type, reason);
        awaitProcessed(messageId);
        return messageId;
    }

    // ---------------------------------------------------------------- produced messages

    List<ConsumerRecord<String, String>> recordsOf(KafkaTestConsumer consumer, LoanRef loan, String messageType) {
        return consumer.poll().stream().filter(r -> r.value() != null && r.value().contains(loan.id().toString()))
                .filter(r -> messageType.equals(KafkaTestConsumer.headers(r).get("messageType"))).toList();
    }

    List<ConsumerRecord<String, String>> awaitCommands(KafkaTestConsumer commands, LoanRef loan, String type,
                                                       int count) {
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(50)).until(() ->
                recordsOf(commands, loan, type).size() >= count);
        return recordsOf(commands, loan, type);
    }

    /** After the outbox has been relayed and the topic read to its end: every command of the type for the loan. */
    List<ConsumerRecord<String, String>> settledRecords(KafkaTestConsumer consumer, LoanRef loan, String type) {
        awaitOutboxDrained();
        consumer.drainToEnd();
        return recordsOf(consumer, loan, type);
    }

    static String messageId(ConsumerRecord<String, String> record) {
        return KafkaTestConsumer.headers(record).get("messageId");
    }

    void assertNothingInDlt(KafkaTestConsumer dlt, LoanRef loan) {
        dlt.drainToEnd();
        assertThat(dlt.records()).noneMatch(r -> loan.id().toString().equals(r.key()));
    }

    // ---------------------------------------------------------------- driving the saga

    /** The due date of an installment, as the REST body shows it. */
    Instant dueAt(LoanRef loan, int number) throws Exception {
        return Instant.parse((String) installment(detail(loan), number).get("dueAt"));
    }

    /** Moves the clock forward to {@code when} (never back) and runs the collection job once. */
    void runCollectionAt(Instant when) {
        if (when.isAfter(clock.instant())) {
            clock.set(when);
        }
        collection.collectDueInstallments();
    }

    /** Waits for the debit command of that installment attempt (identified by its operationId). */
    ConsumerRecord<String, String> awaitDebit(KafkaTestConsumer commands, LoanRef loan, int number, int attempt) {
        String op = installmentOp(loan.id(), number, attempt).toString();
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(50)).until(() ->
                recordsOf(commands, loan, DEBIT).stream().anyMatch(r -> r.value().contains(op)));
        return recordsOf(commands, loan, DEBIT).stream().filter(r -> r.value().contains(op)).findFirst()
                .orElseThrow();
    }

    /** Collects installment {@code number} (first attempt) at its due date and pays it. */
    void payInstallment(KafkaTestConsumer commands, LoanRef loan, int number) throws Exception {
        runCollectionAt(dueAt(loan, number));
        awaitDebit(commands, loan, number, 1);
        replyAndAwait(loan, installmentOp(loan.id(), number, 1), "AccountDebited", null);
        assertThat(installmentStatus(loan.id(), number)).isEqualTo("PAID");
    }

    /** Pays every installment: the loan ends PAID_OFF. */
    void payOff(KafkaTestConsumer commands, LoanRef loan) throws Exception {
        for (int n = 1; n <= loan.termMonths(); n++) {
            payInstallment(commands, loan, n);
        }
        assertThat(status(loan.id())).isEqualTo("PAID_OFF");
    }
}
