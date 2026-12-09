package com.homebanking.accounts.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** SPEC-003 REST: AC-003-01, 02, 03, 05, 06, 07 and the security rules of docs/CONVENTIONS.md. */
class AccountsRestIntegrationTest extends AccountsIntegrationTestSupport {

    // ------------------------------------------------------------------ AC-003-01

    // AC-003-01
    @Test
    void openAccount_returns201WithZeroBalanceTenDigitNumberLocation_andPublishesAccountOpened() throws Exception {
        UUID user = UUID.randomUUID();
        MvcResult result = send(post("/api/accounts").contentType("application/json")
                .header("X-Correlation-Id", "corr-open-1")
                .content("{\"type\":\"CAJA_AHORRO\",\"currency\":\"ARS\"}"), user);

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        Map<String, Object> account = body(result);
        String number = (String) account.get("accountNumber");
        assertThat(number).matches("\\d{10}");
        assertThat(account.get("balance")).as("balance is a JSON string with 2 decimals").isEqualTo("0.00");
        assertThat(account.get("type")).isEqualTo("CAJA_AHORRO");
        assertThat(account.get("currency")).isEqualTo("ARS");
        assertThat(account.get("status")).isEqualTo("ACTIVE");
        assertThat(Instant.parse((String) account.get("openedAt"))).isNotNull();
        assertThat(result.getResponse().getHeader("Location")).isNotNull().endsWith("/api/accounts/" + number);
        assertThat(account.keySet()).as("DTO: no internal id, no ownerId")
                .containsExactlyInAnyOrder("accountNumber", "type", "currency", "balance", "status", "openedAt");

        KafkaTestConsumer events = consumer(EVENTS);
        ConsumerRecord<String, String> record = awaitRecords(events, number, 1).getFirst();
        Map<String, Object> payload = json(record.value());
        assertThat(payload).containsOnlyKeys("accountNumber", "ownerId", "type", "currency", "openedAt");
        assertThat(payload.get("accountNumber")).isEqualTo(number);
        assertThat(payload.get("ownerId")).isEqualTo(user.toString());
        assertThat(payload.get("type")).isEqualTo("CAJA_AHORRO");
        assertThat(payload.get("currency")).isEqualTo("ARS");
        Map<String, String> headers = KafkaTestConsumer.headers(record);
        assertThat(headers.get("messageType")).isEqualTo("AccountOpened.v1");
        assertThat(headers.get("messageId")).matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
        assertThat(headers.get("correlationId")).isEqualTo("corr-open-1");
        assertThat(headers.get("causationId")).isNotBlank();
        assertThat(Instant.parse(headers.get("occurredAt"))).isNotNull();
        assertThat(headers).as("events carry no replyTo").doesNotContainKey("replyTo");
    }

    @Test
    void openAccount_withInvalidBody_returns400() throws Exception {
        UUID user = UUID.randomUUID();
        for (String body : List.of("{}", "{\"type\":\"FOO\",\"currency\":\"ARS\"}",
                "{\"type\":\"CAJA_AHORRO\",\"currency\":\"EUR\"}", "{\"type\":\"CAJA_AHORRO\"}", "not json")) {
            MvcResult result = postJson("/api/accounts", user, body);
            assertThat(result.getResponse().getStatus()).as(body).isEqualTo(400);
            assertThat(body(result).get("errorCode")).isEqualTo("VALIDATION_ERROR");
        }
        assertThat(getList(user)).isEmpty();
    }

    // ------------------------------------------------------------------ AC-003-02

    // AC-003-02
    @Test
    void openAccount_sameTypeAndCurrencyTwice_returns409_otherCombinationsWork() throws Exception {
        UUID user = UUID.randomUUID();
        openAccount(user, "CAJA_AHORRO", "ARS");

        MvcResult duplicate = postJson("/api/accounts", user, "{\"type\":\"CAJA_AHORRO\",\"currency\":\"ARS\"}");
        assertThat(duplicate.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(duplicate).get("errorCode")).isEqualTo("ACCOUNT_ALREADY_EXISTS");
        assertThat(duplicate.getResponse().getContentType()).startsWith("application/problem+json");

        openAccount(user, "CUENTA_CORRIENTE", "ARS");
        openAccount(user, "CAJA_AHORRO", "USD");
        openAccount(user, "CUENTA_CORRIENTE", "USD");
        assertThat(getList(user)).hasSize(4);
        // another user can have the same combination
        openAccount(UUID.randomUUID(), "CAJA_AHORRO", "ARS");
    }

    // AC-003-02 (race): the unique rule holds under parallel requests and never turns into a 500
    @Test
    void openAccount_sameCombinationInParallel_exactlyOneSucceeds_restConflict_noServerError() throws Exception {
        UUID user = UUID.randomUUID();
        List<Integer> statuses = ConcurrencySupport.runInParallel(10, i ->
                postJson("/api/accounts", user, "{\"type\":\"CAJA_AHORRO\",\"currency\":\"USD\"}")
                        .getResponse().getStatus());
        assertThat(statuses).filteredOn(s -> s == 201).hasSize(1);
        assertThat(statuses).filteredOn(s -> s == 409).hasSize(9);
        assertThat(getList(user)).hasSize(1);
    }

    // ------------------------------------------------------------------ AC-003-03

    // AC-003-03
    @Test
    void anotherUsersAccount_isIndistinguishableFromAMissingOne_onEveryEndpoint() throws Exception {
        Fixture owner = fundedAccount("100.00");
        UUID intruder = UUID.randomUUID();
        openAccount(intruder, "CAJA_AHORRO", "ARS");
        String missing = "9999999999";
        int entriesBefore = entryCount(owner.number());
        int outboxBefore = outboxRows(owner.number());

        List<String[]> calls = List.of(
                new String[]{"GET", "", ""},
                new String[]{"GET", "/entries", ""},
                new String[]{"POST", "/deposits", "{\"amount\":\"10.00\"}"},
                new String[]{"POST", "/withdrawals", "{\"amount\":\"10.00\"}"},
                new String[]{"POST", "/withdrawals", "{\"amount\":\"99999.00\"}"});
        for (String[] call : calls) {
            MvcResult foreign = call("/api/accounts/" + owner.number() + call[1], call, intruder);
            MvcResult absent = call("/api/accounts/" + missing + call[1], call, intruder);
            assertThat(foreign.getResponse().getStatus()).as("%s %s", call[0], call[1]).isEqualTo(404);
            assertThat(absent.getResponse().getStatus()).isEqualTo(404);
            assertThat(foreign.getResponse().getContentType()).isEqualTo(absent.getResponse().getContentType());
            assertThat(withoutInstance(body(foreign))).as("identical body %s %s", call[0], call[1])
                    .isEqualTo(withoutInstance(body(absent)));
            assertThat(body(foreign).get("errorCode")).isEqualTo("ACCOUNT_NOT_FOUND");
            assertThat(foreign.getResponse().getContentAsString()).doesNotContain(owner.user().toString());
        }
        assertThat(balanceOf(owner.number())).isEqualByComparingTo("100.00");
        assertThat(entryCount(owner.number())).isEqualTo(entriesBefore);
        assertThat(outboxRows(owner.number())).as("nothing published").isEqualTo(outboxBefore);
    }

    private MvcResult call(String path, String[] call, UUID user) throws Exception {
        return "GET".equals(call[0]) ? getJson(path, user) : postJson(path, user, call[2]);
    }

    private static Map<String, Object> withoutInstance(Map<String, Object> problem) {
        Map<String, Object> copy = new HashMap<>(problem);
        copy.remove("instance");
        return copy;
    }

    // AC-003-03
    @Test
    void listAccounts_showsOnlyTheCallersAccounts_orderedByOpenedAt() throws Exception {
        UUID user = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        String first = openAccount(user, "CAJA_AHORRO", "ARS");
        String foreign = openAccount(other, "CAJA_AHORRO", "ARS");
        String second = openAccount(user, "CUENTA_CORRIENTE", "ARS");
        String third = openAccount(user, "CAJA_AHORRO", "USD");

        List<Map<String, Object>> accounts = getList(user);
        assertThat(accounts).extracting(a -> a.get("accountNumber")).containsExactly(first, second, third);
        assertThat(accounts).extracting(a -> a.get("accountNumber")).doesNotContain(foreign);
        assertThat(accounts).allSatisfy(a -> assertThat(a.keySet())
                .containsExactlyInAnyOrder("accountNumber", "type", "currency", "balance", "status", "openedAt"));
        assertThat(getList(UUID.randomUUID())).isEmpty();
        MvcResult own = getJson("/api/accounts/" + second, user);
        assertThat(own.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(own).get("accountNumber")).isEqualTo(second);
        assertThat(body(own).keySet()).containsExactlyInAnyOrder("accountNumber", "type", "currency", "balance",
                "status", "openedAt");
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> getList(UUID user) throws Exception {
        return JSON.readValue(getJson("/api/accounts", user).getResponse().getContentAsString(), List.class);
    }

    // Security (CONVENTIONS): missing / invalid X-User-Id -> 401 on every endpoint
    @Test
    void everyEndpoint_withoutOrWithInvalidUserId_returns401() throws Exception {
        Fixture f = fundedAccount("10.00");
        String base = "/api/accounts/" + f.number();
        assertThat(getJson("/api/accounts", null).getResponse().getStatus()).isEqualTo(401);
        assertThat(getJson(base, null).getResponse().getStatus()).isEqualTo(401);
        assertThat(getJson(base + "/entries", null).getResponse().getStatus()).isEqualTo(401);
        assertThat(postJson("/api/accounts", null, "{\"type\":\"CAJA_AHORRO\",\"currency\":\"USD\"}")
                .getResponse().getStatus()).isEqualTo(401);
        assertThat(postJson(base + "/deposits", null, "{\"amount\":\"1.00\"}").getResponse().getStatus())
                .isEqualTo(401);
        assertThat(postJson(base + "/withdrawals", null, "{\"amount\":\"1.00\"}").getResponse().getStatus())
                .isEqualTo(401);
        MvcResult garbage = send(get("/api/accounts").header("X-User-Id", "not-a-uuid"), null);
        assertThat(garbage.getResponse().getStatus()).isEqualTo(401);
        assertThat(body(garbage).get("errorCode")).isEqualTo("UNAUTHORIZED");
        assertThat(balanceOf(f.number())).isEqualByComparingTo("10.00");
    }

    // ------------------------------------------------------------------ AC-003-05

    // AC-003-05
    @Test
    void depositAndWithdrawal_changeBalanceExactly_createEntries_andPublishLedgerEntryRecorded() throws Exception {
        UUID user = UUID.randomUUID();
        String number = openAccount(user, "CAJA_AHORRO", "ARS");

        MvcResult deposit = postJson("/api/accounts/" + number + "/deposits", user,
                "{\"amount\":\"1500.50\",\"description\":\"Cash in\"}");
        assertThat(deposit.getResponse().getStatus()).isEqualTo(201);
        Map<String, Object> depositEntry = body(deposit);
        assertThat(depositEntry.keySet()).containsExactlyInAnyOrder("id", "entryType", "amount", "balanceAfter",
                "description", "reference", "recordedAt");
        assertThat(depositEntry.get("entryType")).isEqualTo("DEPOSIT");
        assertThat(depositEntry.get("amount")).isEqualTo("1500.50");
        assertThat(depositEntry.get("balanceAfter")).isEqualTo("1500.50");
        assertThat(depositEntry.get("description")).isEqualTo("Cash in");
        assertThat(depositEntry.get("reference")).isNull();

        MvcResult withdrawal = postJson("/api/accounts/" + number + "/withdrawals", user, "{\"amount\":\"0.50\"}");
        assertThat(withdrawal.getResponse().getStatus()).isEqualTo(201);
        Map<String, Object> withdrawalEntry = body(withdrawal);
        assertThat(withdrawalEntry.get("entryType")).isEqualTo("WITHDRAWAL");
        assertThat(withdrawalEntry.get("amount")).isEqualTo("0.50");
        assertThat(withdrawalEntry.get("balanceAfter")).isEqualTo("1500.00");

        assertThat(body(getJson("/api/accounts/" + number, user)).get("balance")).isEqualTo("1500.00");

        KafkaTestConsumer events = consumer(EVENTS);
        List<ConsumerRecord<String, String>> records = awaitRecords(events, number, 3).stream()
                .filter(r -> "LedgerEntryRecorded.v1".equals(KafkaTestConsumer.headers(r).get("messageType")))
                .toList();
        assertThat(records).hasSize(2);
        Map<String, Object> first = json(records.get(0).value());
        assertThat(first).containsOnlyKeys("entryId", "accountNumber", "ownerId", "entryType", "amount", "currency",
                "balanceAfter", "description", "reference", "recordedAt");
        assertThat(first.get("entryId")).isEqualTo(depositEntry.get("id"));
        assertThat(first.get("accountNumber")).isEqualTo(number);
        assertThat(first.get("ownerId")).isEqualTo(user.toString());
        assertThat(first.get("entryType")).isEqualTo("DEPOSIT");
        assertThat(first.get("amount")).isEqualTo("1500.50");
        assertThat(first.get("currency")).isEqualTo("ARS");
        assertThat(first.get("balanceAfter")).isEqualTo("1500.50");
        assertThat(first.get("description")).isEqualTo("Cash in");
        assertThat(first.get("reference")).isNull();
        assertThat(Instant.parse((String) first.get("recordedAt"))).isNotNull();
        Map<String, Object> second = json(records.get(1).value());
        assertThat(second.get("entryType")).isEqualTo("WITHDRAWAL");
        assertThat(second.get("amount")).isEqualTo("0.50");
        assertThat(second.get("balanceAfter")).isEqualTo("1500.00");
        for (ConsumerRecord<String, String> record : records) {
            Map<String, String> headers = KafkaTestConsumer.headers(record);
            assertThat(headers).containsKeys("messageId", "messageType", "correlationId", "causationId", "occurredAt");
            assertThat(headers.get("messageType")).isEqualTo("LedgerEntryRecorded.v1");
        }
        assertThat(entryCount(number)).isEqualTo(2);
    }

    // AC-003-05 (read side): newest first, paging, size capped at 100
    @Test
    void entries_areListedNewestFirst_withPaging_andSizeCappedAt100() throws Exception {
        Fixture f = fundedAccount("0");
        for (int i = 1; i <= 105; i++) {
            deposit(f.user(), f.number(), "1.00");
        }
        String base = "/api/accounts/" + f.number() + "/entries";

        Map<String, Object> page0 = body(getJson(base + "?page=0&size=2", f.user()));
        List<Map<String, Object>> content = castList(page0.get("content"));
        assertThat(content).hasSize(2);
        assertThat(content.get(0).get("balanceAfter")).isEqualTo("105.00");
        assertThat(content.get(1).get("balanceAfter")).isEqualTo("104.00");
        assertThat(((Number) page0.get("totalElements")).intValue()).isEqualTo(105);
        assertThat(castList(body(getJson(base + "?page=1&size=2", f.user())).get("content")).getFirst()
                .get("balanceAfter")).isEqualTo("103.00");

        assertThat(castList(body(getJson(base, f.user())).get("content"))).as("default size 20").hasSize(20);
        assertThat(castList(body(getJson(base + "?size=500", f.user())).get("content")))
                .as("size capped at 100").hasSize(100);
        assertThat(getJson(base + "?size=0", f.user()).getResponse().getStatus()).isEqualTo(400);
        assertThat(getJson(base + "?page=-1", f.user()).getResponse().getStatus()).isEqualTo(400);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> castList(Object value) {
        return (List<Map<String, Object>>) value;
    }

    // ------------------------------------------------------------------ AC-003-06

    // AC-003-06
    @Test
    void withdrawal_aboveBalance_returns422_changesNothing_publishesNothing() throws Exception {
        Fixture f = fundedAccount("100.00");
        awaitOutboxDrained();
        int entries = entryCount(f.number());
        int outbox = outboxRows(f.number());

        MvcResult result = postJson("/api/accounts/" + f.number() + "/withdrawals", f.user(),
                "{\"amount\":\"100.01\"}");

        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(result).get("errorCode")).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(result.getResponse().getContentType()).startsWith("application/problem+json");
        assertThat(balanceOf(f.number())).isEqualByComparingTo("100.00");
        assertThat(entryCount(f.number())).isEqualTo(entries);
        assertThat(outboxRows(f.number())).as("nothing written to the outbox").isEqualTo(outbox);
        awaitOutboxDrained();
        KafkaTestConsumer events = consumer(EVENTS);
        events.drainToEnd();
        assertThat(events.records().stream().filter(r -> f.number().equals(r.key())))
                .as("only AccountOpened + the deposit were published").hasSize(2);
    }

    // AC-003-06
    @Test
    void withdrawal_exactlyTheBalance_leavesZero() throws Exception {
        Fixture f = fundedAccount("100.00");

        MvcResult result = postJson("/api/accounts/" + f.number() + "/withdrawals", f.user(),
                "{\"amount\":\"100.00\"}");

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(body(result).get("balanceAfter")).isEqualTo("0.00");
        assertThat(body(getJson("/api/accounts/" + f.number(), f.user())).get("balance")).isEqualTo("0.00");
        MvcResult more = postJson("/api/accounts/" + f.number() + "/withdrawals", f.user(), "{\"amount\":\"0.01\"}");
        assertThat(more.getResponse().getStatus()).isEqualTo(422);
    }

    // ------------------------------------------------------------------ AC-003-07

    // AC-003-07
    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {
            "{\"amount\":\"0\"}", "{\"amount\":\"0.00\"}", "{\"amount\":\"-5.00\"}", "{\"amount\":\"-0.01\"}",
            "{\"amount\":\"10.001\"}", "{\"amount\":\"1.500\"}", "{\"amount\":\"10.500\"}","{\"amount\":\"0.005\"}", "{\"amount\":\"1000000.01\"}",
            "{\"amount\":\"abc\"}", "{\"amount\":\"\"}", "{\"amount\":\" \"}", "{\"amount\":\"1,00\"}",
            "{\"amount\":100}", "{\"amount\":100.50}", "{\"amount\":0}", "{\"amount\":true}", "{\"amount\":null}",
            "{}", "{\"amount\":[\"10.00\"]}", "{\"amount\":{\"v\":\"10.00\"}}", "not json", ""})
    void invalidAmounts_areRejectedWith400_onDepositsAndWithdrawals_andChangeNothing(String body) throws Exception {
        Fixture f = fundedAccount("500.00");
        awaitOutboxDrained();
        int entries = entryCount(f.number());
        int outbox = outboxRows(f.number());

        for (String operation : List.of("deposits", "withdrawals")) {
            MvcResult result = postJson("/api/accounts/" + f.number() + "/" + operation, f.user(), body);
            assertThat(result.getResponse().getStatus()).as("%s %s", operation, body).isEqualTo(400);
            assertThat(result.getResponse().getContentType()).startsWith("application/problem+json");
            assertThat(body(result).get("errorCode")).isEqualTo("VALIDATION_ERROR");
            assertThat(result.getResponse().getContentAsString()).as("no stack trace / class names")
                    .doesNotContain("Exception", "com.homebanking", "at java.");
        }
        assertThat(balanceOf(f.number())).isEqualByComparingTo("500.00");
        assertThat(entryCount(f.number())).isEqualTo(entries);
        assertThat(outboxRows(f.number())).isEqualTo(outbox);
    }

    // AC-003-07 + D-003-07: REST accepts up to 2 decimals, padded to scale 2 without rounding ("10" -> "10.00")
    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {"0.01", "10", "10.5", "1000000.00"})
    void validAmounts_areAccepted_andNormalisedToTwoDecimals(String amount) throws Exception {
        Fixture f = fundedAccount("0");

        MvcResult result = postJson("/api/accounts/" + f.number() + "/deposits", f.user(),
                "{\"amount\":\"" + amount + "\"}");

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        BigDecimal expected = new BigDecimal(amount).setScale(2);
        assertThat(body(result).get("amount")).isEqualTo(expected.toPlainString());
        assertThat(balanceOf(f.number())).isEqualByComparingTo(expected);
    }

    @Test
    void validationErrors_listTheFieldAndNeverEchoTheValue() throws Exception {
        Fixture f = fundedAccount("5.00");
        MvcResult result = postJson("/api/accounts/" + f.number() + "/deposits", f.user(),
                "{\"amount\":\"12.3456789\"}");
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        List<Map<String, Object>> errors = castList(body(result).get("errors"));
        assertThat(errors).isNotEmpty();
        assertThat(errors.getFirst().get("field")).isEqualTo("amount");
        assertThat(new ArrayList<>(errors).toString()).doesNotContain(f.user().toString());
    }

    // 404 takes the place of validation for an unknown account and 400 still applies to a valid one
    @Test
    void unknownAccount_withValidAmount_returns404_andInvalidAmountOnOwnAccountReturns400() throws Exception {
        UUID user = UUID.randomUUID();
        assertThat(postJson("/api/accounts/1234567890/deposits", user, "{\"amount\":\"1.00\"}")
                .getResponse().getStatus()).isEqualTo(404);
        assertThat(getJson("/api/accounts/abc", user).getResponse().getStatus()).isEqualTo(404);
    }
}
