package com.homebanking.fixeddeposits.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class FixedDepositsRestIntegrationTest extends FixedDepositsIntegrationTestSupport {

    private static Map<String, Object> withoutInstance(Map<String, Object> problem) {
        Map<String, Object> copy = new java.util.HashMap<>(problem);
        copy.remove("instance"); // the path the caller itself requested
        return copy;
    }

    private record Acc(UUID owner, String number) {
    }

    private Acc account(String currency) {
        UUID owner = UUID.randomUUID();
        return new Acc(owner, openAccount(owner, currency));
    }

    // ------------------------------------------------------------------ AC-010-01

    // AC-010-01
    @Test
    void createDeposit_valid_returns202WithLocationAndPendingAndPublishesExactlyOneDebit() throws Exception {
        Acc a = account("ARS");
        KafkaTestConsumer commands = consumer(COMMANDS);
        String corr = UUID.randomUUID().toString();

        MvcResult result = postDeposit(a.owner(), corr, depositBody(a.number(), "\"100000.00\"", 30));

        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        Map<String, Object> body = body(result);
        assertThat(body).containsOnlyKeys("id", "status");
        assertThat(body.get("status")).isEqualTo("PENDING");
        UUID id = UUID.fromString((String) body.get("id"));
        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/api/fixed-deposits/" + id);
        Dep dep = new Dep(id, a.owner(), a.number(), corr);

        // frozen rate, interest and payout
        Map<String, Object> view = detail(dep);
        assertThat(view.get("status")).isEqualTo("PENDING");
        assertThat(view.get("annualRate")).isEqualTo("29.00");
        assertThat(view.get("interest")).isEqualTo("2383.56");
        assertThat(view.get("payoutAmount")).isEqualTo("102383.56");
        assertThat(view.get("amount")).isEqualTo("100000.00");
        assertThat(view.get("currency")).isEqualTo("ARS");
        assertThat(view.get("termDays")).isEqualTo(30);
        assertThat(view.get("accountNumber")).isEqualTo(a.number());
        assertThat(view.get("constitutedAt")).isNull();
        assertThat(view.get("maturesAt")).isNull();
        assertThat(view.get("paidAt")).isNull();
        assertThat(view.get("failureReason")).isNull();
        assertThat(view.get("createdAt")).isNotNull();

        List<ConsumerRecord<String, String>> debits = awaitCommands(commands, dep, "DebitAccount.v1", 1);
        assertThat(settledRecords(commands, dep, "DebitAccount.v1")).hasSize(1);
        ConsumerRecord<String, String> debit = debits.getFirst();
        assertThat(debit.key()).isEqualTo(a.number());
        Map<String, Object> payload = json(debit.value());
        assertThat(payload).containsOnlyKeys("operationId", "sagaId", "accountNumber", "requestedBy", "amount",
                "currency", "entryType", "description");
        assertThat(payload.get("operationId")).isEqualTo(op(id, "debit").toString());
        assertThat(payload.get("sagaId")).isEqualTo(id.toString());
        assertThat(payload.get("accountNumber")).isEqualTo(a.number());
        assertThat(payload.get("requestedBy")).isEqualTo(a.owner().toString());
        assertThat(payload.get("amount")).isEqualTo("100000.00");
        assertThat(payload.get("currency")).isEqualTo("ARS");
        assertThat(payload.get("entryType")).isEqualTo("FIXED_DEPOSIT_DEBIT");
        assertThat(payload.get("description")).isNull();
        assertEnvelope(debit, "DebitAccount.v1", corr, null, REPLIES);
        assertThat(recordsOf(commands, dep, "CreditAccount.v1")).isEmpty();
    }

    // AC-010-01: the interest of the deposit is computed with the rate of the currency and the term
    @ParameterizedTest
    @CsvSource({"USD,103.00,365,1.50,1.54,104.54", "ARS,1000.00,60,30.00,49.32,1049.32",
            "USD,100.00,30,0.50,0.04,100.04"})
    void createDeposit_otherCurrenciesAndTerms_freezeTheRateOfTheTable(String currency, String amount, int term,
                                                                       String rate, String interest, String payout)
            throws Exception {
        Acc a = account(currency);

        MvcResult result = postDeposit(a.owner(), null, depositBody(a.number(), "\"" + amount + "\"", term));

        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        Dep dep = new Dep(UUID.fromString((String) body(result).get("id")), a.owner(), a.number(), "x");
        Map<String, Object> view = detail(dep);
        assertThat(view.get("annualRate")).isEqualTo(rate);
        assertThat(view.get("interest")).isEqualTo(interest);
        assertThat(view.get("payoutAmount")).isEqualTo(payout);
        assertThat(view.get("currency")).isEqualTo(currency);
    }

    // ------------------------------------------------------------------ AC-010-02

    private void assertRejectedWithNothingStored(MvcResult result, int status, String code, int depositsBefore,
                                                 int outboxBefore) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(status);
        assertThat(body(result).get("errorCode")).isEqualTo(code);
        assertThat(result.getResponse().getHeader("Location")).isNull();
        assertThat(count("fixed_deposit")).isEqualTo(depositsBefore);
        awaitOutboxDrained();
        assertThat(count("outbox_message")).isEqualTo(outboxBefore);
    }

    // AC-010-02 (1: body)
    @ParameterizedTest
    @ValueSource(strings = {"\"0\"", "\"0.00\"", "\"-5\"", "\"-1000.00\"", "\"1000.123\"", "\"1000.001\"",
            "\"1000000.01\"", "\"abc\"", "\"1e3\"", "\"\"", "\" \"", "\"1,5\"", "\"+5000\"", "100000", "100000.50",
            "null", "true", "{}", "[]"})
    void createDeposit_invalidAmount_returns400ValidationErrorAndPublishesNothing(String amountLiteral)
            throws Exception {
        Acc a = account("ARS");
        int deposits = count("fixed_deposit");
        int outbox = count("outbox_message");

        MvcResult result = postDeposit(a.owner(), null, depositBody(a.number(), amountLiteral, 30));

        assertRejectedWithNothingStored(result, 400, "VALIDATION_ERROR", deposits, outbox);
    }

    // AC-010-02 (1: body): termDays must be an integer; account and body must be present
    @ParameterizedTest
    @ValueSource(strings = {"{}", "", "not json",
            "{\"amount\":\"5000.00\",\"termDays\":30}",
            "{\"accountNumber\":\"\",\"amount\":\"5000.00\",\"termDays\":30}",
            "{\"accountNumber\":\"0000000001\",\"termDays\":30}",
            "{\"accountNumber\":\"0000000001\",\"amount\":\"5000.00\"}",
            "{\"accountNumber\":\"0000000001\",\"amount\":\"5000.00\",\"termDays\":null}",
            "{\"accountNumber\":\"0000000001\",\"amount\":\"5000.00\",\"termDays\":30.5}",
            "{\"accountNumber\":\"0000000001\",\"amount\":\"5000.00\",\"termDays\":\"30\"}",
            "{\"accountNumber\":\"0000000001\",\"amount\":\"5000.00\",\"termDays\":\"abc\"}",
            "{\"accountNumber\":123,\"amount\":\"5000.00\",\"termDays\":30}"})
    void createDeposit_invalidBody_returns400ValidationErrorAndPublishesNothing(String body) throws Exception {
        int deposits = count("fixed_deposit");
        int outbox = count("outbox_message");

        MvcResult result = postDeposit(UUID.randomUUID(), null, body);

        assertRejectedWithNothingStored(result, 400, "VALIDATION_ERROR", deposits, outbox);
    }

    // AC-010-02 (2): another user's account and a missing account answer identically
    @Test
    void createDeposit_anotherUsersAccountOrMissingAccount_returnsIdentical404AndPublishesNothing() throws Exception {
        Acc a = account("ARS");
        UUID intruder = UUID.randomUUID();
        int deposits = count("fixed_deposit");
        int outbox = count("outbox_message");

        MvcResult notOwned = postDeposit(intruder, null, depositBody(a.number(), "\"5000.00\"", 30));
        MvcResult missing = postDeposit(intruder, null, depositBody("9999999999", "\"5000.00\"", 30));

        assertRejectedWithNothingStored(notOwned, 404, "ACCOUNT_NOT_FOUND", deposits, outbox);
        assertRejectedWithNothingStored(missing, 404, "ACCOUNT_NOT_FOUND", deposits, outbox);
        assertThat(withoutInstance(body(notOwned))).isEqualTo(withoutInstance(body(missing)));
        assertThat(notOwned.getResponse().getContentAsString()).doesNotContain(a.owner().toString());
    }

    // AC-010-02 (3)
    @ParameterizedTest
    @ValueSource(ints = {1, 29, 31, 45, 364, 366, 0, -30})
    void createDeposit_termNotOffered_returns422AndPublishesNothing(int term) throws Exception {
        Acc a = account("ARS");
        int deposits = count("fixed_deposit");
        int outbox = count("outbox_message");

        MvcResult result = postDeposit(a.owner(), null, depositBody(a.number(), "\"5000.00\"", term));

        assertRejectedWithNothingStored(result, 422, "TERM_NOT_OFFERED", deposits, outbox);
    }

    // AC-010-02 (4)
    @ParameterizedTest
    @CsvSource({"ARS,999.99", "ARS,0.01", "USD,99.99", "USD,1.00"})
    void createDeposit_underTheMinimum_returns422AndPublishesNothing(String currency, String amount) throws Exception {
        Acc a = account(currency);
        int deposits = count("fixed_deposit");
        int outbox = count("outbox_message");

        MvcResult result = postDeposit(a.owner(), null, depositBody(a.number(), "\"" + amount + "\"", 30));

        assertRejectedWithNothingStored(result, 422, "AMOUNT_BELOW_MINIMUM", deposits, outbox);
    }

    // AC-010-02: exactly the minimum is accepted
    @ParameterizedTest
    @CsvSource({"ARS,1000.00", "USD,100.00"})
    void createDeposit_exactlyTheMinimum_isAccepted(String currency, String amount) throws Exception {
        Acc a = account(currency);

        MvcResult result = postDeposit(a.owner(), null, depositBody(a.number(), "\"" + amount + "\"", 30));

        assertThat(result.getResponse().getStatus()).isEqualTo(202);
    }

    // AC-010-02 (5) + D-010-08
    @ParameterizedTest
    @CsvSource({"ARS,1000000.00", "ARS,976800.00", "USD,1000000.00", "ARS,999999.99"})
    void createDeposit_payoutAboveMaximum_returns422AndPublishesNothing(String currency, String amount)
            throws Exception {
        Acc a = account(currency);
        int deposits = count("fixed_deposit");
        int outbox = count("outbox_message");

        MvcResult result = postDeposit(a.owner(), null, depositBody(a.number(), "\"" + amount + "\"", 30));

        assertRejectedWithNothingStored(result, 422, "PAYOUT_ABOVE_MAXIMUM", deposits, outbox);
    }

    // AC-010-02 (5): a payout that fits is accepted (976700.00 + 23280.25 = 999980.25)
    @Test
    void createDeposit_payoutJustUnderTheMaximum_isAccepted() throws Exception {
        Acc a = account("ARS");

        MvcResult result = postDeposit(a.owner(), null, depositBody(a.number(), "\"976700.00\"", 30));

        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        Dep dep = new Dep(UUID.fromString((String) body(result).get("id")), a.owner(), a.number(), "x");
        assertThat(detail(dep).get("payoutAmount")).isEqualTo("999980.25");
    }

    // AC-010-02: validation order 1 body, 2 account, 3 term, 4 minimum
    @Test
    void createDeposit_validationOrder_bodyThenAccountThenTermThenMinimum() throws Exception {
        Acc a = account("ARS");
        UUID intruder = UUID.randomUUID();

        // body error wins over a foreign account
        assertThat(postDeposit(intruder, null, depositBody(a.number(), "\"0\"", 45)).getResponse().getStatus())
                .isEqualTo(400);
        // foreign account wins over term and minimum
        assertThat(postDeposit(intruder, null, depositBody(a.number(), "\"1.00\"", 45)).getResponse().getStatus())
                .isEqualTo(404);
        // term wins over minimum
        assertThat(body(postDeposit(a.owner(), null, depositBody(a.number(), "\"1.00\"", 45))).get("errorCode"))
                .isEqualTo("TERM_NOT_OFFERED");
        // minimum wins over payout limits (nothing to compare), and the funds are not checked here
        assertThat(postDeposit(a.owner(), null, depositBody(a.number(), "\"500000.00\"", 30)).getResponse()
                .getStatus()).isEqualTo(202);
    }

    // ------------------------------------------------------------------ AC-010-11 / AC-010-16 (401)

    // AC-010-16
    @Test
    void everyEndpoint_withoutUserIdHeader_returns401() throws Exception {
        assertThat(postDeposit(null, null, depositBody("0000000001", "\"5000.00\"", 30)).getResponse().getStatus())
                .isEqualTo(401);
        for (String path : List.of("/api/fixed-deposits", "/api/fixed-deposits/" + UUID.randomUUID(),
                "/api/fixed-deposits/rates", "/api/fixed-deposits/quote?currency=ARS&amount=1000.00&termDays=30")) {
            MvcResult result = getJson(path, null);
            assertThat(result.getResponse().getStatus()).as(path).isEqualTo(401);
            assertThat(body(result).get("errorCode")).isEqualTo("UNAUTHORIZED");
        }
    }

    // AC-010-16: a header that is not a UUID is not a user
    @Test
    void request_withInvalidUserId_returns401() throws Exception {
        MvcResult result = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/api/fixed-deposits").header("X-User-Id", "not-a-uuid")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(401);
    }

    // ------------------------------------------------------------------ AC-010-11

    // AC-010-11
    @Test
    void detail_ofAnotherUsersDeposit_isIdenticalToAMissingOne_andOwnerSeesNoInternals() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Dep dep = newDeposit(commands);
        UUID intruder = UUID.randomUUID();

        MvcResult foreign = getJson("/api/fixed-deposits/" + dep.id(), intruder);
        MvcResult missing = getJson("/api/fixed-deposits/" + UUID.randomUUID(), intruder);
        MvcResult malformed = getJson("/api/fixed-deposits/not-a-uuid", intruder);

        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(malformed.getResponse().getStatus()).isEqualTo(404);
        assertThat(withoutInstance(body(foreign))).isEqualTo(withoutInstance(body(missing)));
        assertThat(body(foreign).get("errorCode")).isEqualTo("FIXED_DEPOSIT_NOT_FOUND");
        assertThat(foreign.getResponse().getContentAsString()).doesNotContain(dep.account())
                .doesNotContain(dep.owner().toString());

        MvcResult own = getJson("/api/fixed-deposits/" + dep.id(), dep.owner());
        assertThat(own.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(own)).containsOnlyKeys("id", "accountNumber", "currency", "amount", "termDays", "annualRate",
                "interest", "payoutAmount", "status", "failureReason", "createdAt", "constitutedAt", "maturesAt",
                "paidAt", "updatedAt");
    }

    // AC-010-11, D-004-06 page shape, newest first, cap 100
    @Test
    void list_showsOnlyTheCallersDeposits_newestFirst_paged_andSizeCappedAt100() throws Exception {
        Acc a = account("ARS");
        Acc other = account("ARS");
        List<String> ids = new java.util.ArrayList<>();
        for (int i = 0; i < 3; i++) {
            clock.advance(java.time.Duration.ofSeconds(1));
            MvcResult r = postDeposit(a.owner(), null, depositBody(a.number(), "\"5000.00\"", 30));
            assertThat(r.getResponse().getStatus()).isEqualTo(202);
            ids.add((String) body(r).get("id"));
        }
        postDeposit(other.owner(), null, depositBody(other.number(), "\"5000.00\"", 30));

        Map<String, Object> page = body(getJson("/api/fixed-deposits?page=0&size=2", a.owner()));

        assertThat(page).containsOnlyKeys("content", "page", "size", "totalElements", "totalPages");
        assertThat(page.get("totalElements")).isEqualTo(3);
        assertThat(page.get("totalPages")).isEqualTo(2);
        assertThat(page.get("size")).isEqualTo(2);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> content = (List<Map<String, Object>>) page.get("content");
        assertThat(content).extracting(m -> m.get("id")).containsExactly(ids.get(2), ids.get(1));
        Map<String, Object> second = body(getJson("/api/fixed-deposits?page=1&size=2", a.owner()));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> content2 = (List<Map<String, Object>>) second.get("content");
        assertThat(content2).extracting(m -> m.get("id")).containsExactly(ids.get(0));
        assertThat(content.getFirst()).containsKeys("id", "accountNumber", "status", "payoutAmount");

        assertThat(body(getJson("/api/fixed-deposits?size=1000", a.owner())).get("size")).isEqualTo(100);
        Map<String, Object> empty = body(getJson("/api/fixed-deposits", UUID.randomUUID()));
        assertThat(empty.get("totalElements")).isEqualTo(0);
        assertThat((List<?>) empty.get("content")).isEmpty();
    }

    // ------------------------------------------------------------------ AC-010-12

    // AC-010-12
    @Test
    @SuppressWarnings("unchecked")
    void rates_returnsTermsRatesOrderedByCurrencyThenTermAndLimits() throws Exception {
        MvcResult result = getJson("/api/fixed-deposits/rates", UUID.randomUUID());

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> body = body(result);
        assertThat(body).containsOnlyKeys("terms", "rates", "limits");
        assertThat(body.get("terms")).isEqualTo(List.of(30, 60, 90, 180, 365));
        List<Map<String, Object>> rates = (List<Map<String, Object>>) body.get("rates");
        assertThat(rates).hasSize(10);
        assertThat(rates).extracting(r -> r.get("currency") + "/" + r.get("termDays") + "/" + r.get("annualRate"))
                .containsExactly("ARS/30/29.00", "ARS/60/30.00", "ARS/90/31.00", "ARS/180/32.00", "ARS/365/33.00",
                        "USD/30/0.50", "USD/60/0.75", "USD/90/1.00", "USD/180/1.25", "USD/365/1.50");
        List<Map<String, Object>> limits = (List<Map<String, Object>>) body.get("limits");
        assertThat(limits).extracting(l -> l.get("currency") + "/" + l.get("minimumAmount") + "/"
                + l.get("maximumAmount")).containsExactly("ARS/1000.00/1000000.00", "USD/100.00/1000000.00");
    }

    // AC-010-12
    @Test
    void quote_returnsTheSpecExampleAndStoresAndSendsNothing() throws Exception {
        int deposits = count("fixed_deposit");
        awaitOutboxDrained();
        int outbox = count("outbox_message");

        MvcResult result = getJson("/api/fixed-deposits/quote?currency=ARS&amount=100000.00&termDays=30",
                UUID.randomUUID());

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> body = body(result);
        assertThat(body).containsOnlyKeys("currency", "amount", "termDays", "annualRate", "interest", "payoutAmount",
                "estimatedMaturesAt");
        assertThat(body.get("currency")).isEqualTo("ARS");
        assertThat(body.get("amount")).isEqualTo("100000.00");
        assertThat(body.get("termDays")).isEqualTo(30);
        assertThat(body.get("annualRate")).isEqualTo("29.00");
        assertThat(body.get("interest")).isEqualTo("2383.56");
        assertThat(body.get("payoutAmount")).isEqualTo("102383.56");
        assertThat(Instant.parse((String) body.get("estimatedMaturesAt")))
                .isEqualTo(clock.instant().plus(DAY.multipliedBy(30)));
        assertThat(count("fixed_deposit")).isEqualTo(deposits);
        assertThat(count("outbox_message")).isEqualTo(outbox);
    }

    // AC-010-12 (HALF_EVEN example), amount padded to 2 decimals
    @Test
    void quote_halfEvenExampleAndAmountWithoutDecimals() throws Exception {
        Map<String, Object> body = body(getJson("/api/fixed-deposits/quote?currency=USD&amount=103.00&termDays=365",
                UUID.randomUUID()));
        assertThat(body.get("interest")).isEqualTo("1.54");
        assertThat(body.get("payoutAmount")).isEqualTo("104.54");
        assertThat(body.get("annualRate")).isEqualTo("1.50");

        Map<String, Object> padded = body(getJson("/api/fixed-deposits/quote?currency=ARS&amount=5000&termDays=60",
                UUID.randomUUID()));
        assertThat(padded.get("amount")).isEqualTo("5000.00");
        assertThat(padded.get("annualRate")).isEqualTo("30.00");
    }

    // AC-010-12
    @ParameterizedTest
    @ValueSource(strings = {
            "currency=ARS&amount=1000.00",
            "currency=ARS&termDays=30",
            "amount=1000.00&termDays=30",
            "currency=EUR&amount=1000.00&termDays=30",
            "currency=ARS&amount=1000.123&termDays=30",
            "currency=ARS&amount=abc&termDays=30",
            "currency=ARS&amount=0&termDays=30",
            "currency=ARS&amount=-1000.00&termDays=30",
            "currency=ARS&amount=1000000.01&termDays=30",
            "currency=ARS&amount=1000.00&termDays=abc",
            "currency=ARS&amount=1000.00&termDays=30.5"})
    void quote_invalidOrMissingParams_return400ValidationError(String query) throws Exception {
        MvcResult result = getJson("/api/fixed-deposits/quote?" + query, UUID.randomUUID());

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(result).get("errorCode")).isEqualTo("VALIDATION_ERROR");
    }

    // AC-010-12
    @ParameterizedTest
    @CsvSource({
            "currency=ARS&amount=1000.00&termDays=45,TERM_NOT_OFFERED",
            "currency=ARS&amount=999.99&termDays=30,AMOUNT_BELOW_MINIMUM",
            "currency=USD&amount=99.99&termDays=30,AMOUNT_BELOW_MINIMUM",
            "currency=ARS&amount=1000000.00&termDays=30,PAYOUT_ABOVE_MAXIMUM"})
    void quote_businessErrors_return422(String query, String code) throws Exception {
        MvcResult result = getJson("/api/fixed-deposits/quote?" + query, UUID.randomUUID());

        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(result).get("errorCode")).isEqualTo(code);
    }
}
