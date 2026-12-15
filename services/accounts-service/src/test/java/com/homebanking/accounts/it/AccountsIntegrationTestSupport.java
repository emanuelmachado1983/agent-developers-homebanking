package com.homebanking.accounts.it;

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

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * One cached Spring context for the accounts-service integration tests: REST through MockMvc, an embedded broker, the
 * outbox relay running as in production. Every test is checked against the ledger invariant afterwards (AC-003-14).
 * No test is {@code @Transactional}.
 */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 3,
        topics = {"users.events", "accounts.commands", "accounts.events", "transfers.replies", "other.replies",
                "fixed-deposits.replies"},
        brokerProperties = {"group.initial.rebalance.delay.ms=0", "offsets.topic.num.partitions=1"})
abstract class AccountsIntegrationTestSupport {

    static final Duration TIMEOUT = Duration.ofSeconds(90);
    static final String COMMANDS = "accounts.commands";
    static final String COMMANDS_DLT = "accounts.commands-dlt";
    static final String EVENTS = "accounts.events";
    static final String REPLIES = "transfers.replies";
    static final String USERS = "users.events";
    static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    EmbeddedKafkaBroker broker;

    private final List<KafkaTestConsumer> consumers = new ArrayList<>();

    @AfterEach
    void closeConsumersAndCheckLedgerInvariant() {
        consumers.forEach(KafkaTestConsumer::close);
        consumers.clear();
        assertLedgerInvariantHolds(); // AC-003-14
    }

    // ---------------------------------------------------------------- invariant

    /** AC-003-14: for every account balance == sum(credits) - sum(debits), >= 0, latest balanceAfter == balance. */
    void assertLedgerInvariantHolds() {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select a.account_number, a.balance,
                  coalesce(sum(case when l.entry_type in ('DEPOSIT','TRANSFER_IN','TRANSFER_REVERSAL','FIXED_DEPOSIT_PAYOUT','LOAN_DISBURSEMENT')
                                    then l.amount else -l.amount end), 0) as net,
                  count(l.seq) as entries
                from account a left join ledger_entry l on l.account_number = a.account_number
                group by a.account_number, a.balance""");
        for (Map<String, Object> row : rows) {
            String number = (String) row.get("ACCOUNT_NUMBER");
            BigDecimal balance = (BigDecimal) row.get("BALANCE");
            BigDecimal net = (BigDecimal) row.get("NET");
            assertThat(balance).as("balance of %s is never negative", number).isGreaterThanOrEqualTo(BigDecimal.ZERO);
            assertThat(balance).as("balance == credits - debits of %s", number).isEqualByComparingTo(net);
            List<BigDecimal> last = jdbc.queryForList(
                    "select balance_after from ledger_entry where account_number = ? order by seq desc limit 1",
                    BigDecimal.class, number);
            if (last.isEmpty()) {
                assertThat(balance).as("no entries => balance 0 for %s", number).isEqualByComparingTo("0.00");
            } else {
                assertThat(last.getFirst()).as("latest balanceAfter == balance of %s", number)
                        .isEqualByComparingTo(balance);
            }
        }
    }

    // ---------------------------------------------------------------- REST helpers

    MvcResult send(MockHttpServletRequestBuilder request, UUID user) throws Exception {
        if (user != null) {
            request.header("X-User-Id", user.toString());
        }
        return mvc.perform(request).andReturn();
    }

    MvcResult postJson(String path, UUID user, String body) throws Exception {
        return send(post(path).contentType(MediaType.APPLICATION_JSON).content(body), user);
    }

    MvcResult getJson(String path, UUID user) throws Exception {
        return send(get(path), user);
    }

    String openAccount(UUID user, String type, String currency) throws Exception {
        MvcResult result = postJson("/api/accounts", user,
                "{\"type\":\"" + type + "\",\"currency\":\"" + currency + "\"}");
        assertThat(result.getResponse().getStatus()).as("open %s %s", type, currency).isEqualTo(201);
        return (String) body(result).get("accountNumber");
    }

    /** An ARS savings account of a fresh user with the given opening balance (a deposit). */
    Fixture fundedAccount(String balance) throws Exception {
        UUID user = UUID.randomUUID();
        String number = openAccount(user, "CAJA_AHORRO", "ARS");
        if (new BigDecimal(balance).signum() > 0) {
            deposit(user, number, balance);
        }
        return new Fixture(user, number);
    }

    record Fixture(UUID user, String number) {
    }

    void deposit(UUID user, String number, String amount) throws Exception {
        MvcResult result = postJson("/api/accounts/" + number + "/deposits", user,
                "{\"amount\":\"" + amount + "\"}");
        assertThat(result.getResponse().getStatus()).as("deposit %s", amount).isEqualTo(201);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> body(MvcResult result) throws Exception {
        return JSON.readValue(result.getResponse().getContentAsString(), Map.class);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> json(String text) {
        return JSON.readValue(text, Map.class);
    }

    BigDecimal balanceOf(String number) {
        return jdbc.queryForObject("select balance from account where account_number = ?", BigDecimal.class, number);
    }

    int entryCount(String number) {
        return jdbc.queryForObject("select count(*) from ledger_entry where account_number = ?", Integer.class, number);
    }

    int outboxRows(String key) {
        return jdbc.queryForObject("select count(*) from outbox_message where message_key = ?", Integer.class, key);
    }

    void awaitOutboxDrained() {
        await().atMost(TIMEOUT).until(() ->
                jdbc.queryForObject("select count(*) from outbox_message where published_at is null",
                        Integer.class) == 0);
    }

    // ---------------------------------------------------------------- Kafka helpers

    KafkaTestConsumer consumer(String... topics) {
        KafkaTestConsumer consumer = KafkaTestConsumer.forTopics(broker, topics);
        consumers.add(consumer);
        return consumer;
    }

    List<ConsumerRecord<String, String>> awaitRecords(KafkaTestConsumer consumer, String key, int count) {
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(50)).until(() -> consumer.withKey(key).size() >= count);
        return consumer.withKey(key);
    }

    /** Waits until {@code count} records whose key is in {@code keys} are received (any order). */
    List<ConsumerRecord<String, String>> awaitRecords(KafkaTestConsumer consumer, Set<String> keys, int count) {
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(50)).until(() ->
                consumer.poll().stream().filter(r -> keys.contains(r.key())).count() >= count);
        return consumer.records().stream().filter(r -> keys.contains(r.key())).toList();
    }

    static String debitJson(UUID operationId, UUID sagaId, String account, UUID requestedBy, String amount,
                            String currency) {
        return "{\"operationId\":\"" + operationId + "\",\"sagaId\":\"" + sagaId + "\",\"accountNumber\":\""
                + account + "\",\"requestedBy\":" + (requestedBy == null ? "null" : "\"" + requestedBy + "\"")
                + ",\"amount\":" + quoted(amount) + ",\"currency\":" + quoted(currency)
                + ",\"entryType\":\"TRANSFER_OUT\",\"description\":\"test debit\"}";
    }

    static String creditJson(UUID operationId, UUID sagaId, String account, String amount, String currency,
                             String entryType) {
        return "{\"operationId\":\"" + operationId + "\",\"sagaId\":\"" + sagaId + "\",\"accountNumber\":\""
                + account + "\",\"amount\":" + quoted(amount) + ",\"currency\":" + quoted(currency)
                + ",\"entryType\":\"" + entryType + "\",\"description\":\"test credit\"}";
    }

    private static String quoted(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    /** Sends a DebitAccount command as transfers-service would, with a fresh messageId. Returns the messageId. */
    String sendDebit(String key, UUID operationId, UUID sagaId, String account, UUID requestedBy, String amount,
                     String currency) {
        String messageId = UUID.randomUUID().toString();
        sendCommand(messageId, "DebitAccount.v1", key, debitJson(operationId, sagaId, account, requestedBy, amount,
                currency), REPLIES, "corr-" + sagaId);
        return messageId;
    }

    String sendCredit(String key, UUID operationId, UUID sagaId, String account, String amount, String currency,
                      String entryType) {
        String messageId = UUID.randomUUID().toString();
        sendCommand(messageId, "CreditAccount.v1", key, creditJson(operationId, sagaId, account, amount, currency,
                entryType), REPLIES, "corr-" + sagaId);
        return messageId;
    }

    void sendCommand(String messageId, String type, String key, String json, String replyTo, String correlationId) {
        Map<String, String> headers = KafkaTestProducer.commandEnvelope(messageId, type, correlationId, replyTo);
        KafkaTestProducer.send(broker, COMMANDS, key, json, headers);
    }

    /**
     * accounts-service handles one partition's records in order: a command with the same key that is answered proves
     * everything sent before it with that key has been processed.
     */
    void awaitProcessedUpTo(KafkaTestConsumer replies, String key) {
        UUID saga = UUID.randomUUID();
        sendDebit(key, UUID.randomUUID(), saga, "0000000000", null, "1.00", "ARS");
        awaitRecords(replies, saga.toString(), 1);
    }

    static Set<String> keys(List<UUID> ids) {
        return ids.stream().map(UUID::toString).collect(Collectors.toSet());
    }
}
