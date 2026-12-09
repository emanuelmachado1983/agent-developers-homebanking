package com.homebanking.transfers.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TransfersRestIntegrationTest extends TransfersIntegrationTestSupport {

    private record Accounts(UUID sender, UUID receiver, String source, String destination) {
    }

    private Accounts accounts() {
        UUID sender = UUID.randomUUID();
        UUID receiver = UUID.randomUUID();
        return new Accounts(sender, receiver, openAccount(sender, "ARS"), openAccount(receiver, "ARS"));
    }

    // ------------------------------------------------------------------ AC-004-01

    // AC-004-01
    @Test
    void createTransfer_valid_returns202WithLocationAndPendingAndPublishesExactlyOneDebit() throws Exception {
        Accounts a = accounts();
        KafkaTestConsumer commands = consumer(COMMANDS);
        String corr = UUID.randomUUID().toString();

        MvcResult result = postTransfer(a.sender(), corr, transferBody(a.source(), a.destination(), "\"100.00\"", "rent"));

        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        Map<String, Object> body = body(result);
        assertThat(body).containsOnlyKeys("id", "status");
        assertThat(body.get("status")).isEqualTo("PENDING");
        UUID id = UUID.fromString((String) body.get("id"));
        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/api/transfers/" + id);

        Saga saga = new Saga(id, a.sender(), a.receiver(), a.source(), a.destination(), corr);
        List<ConsumerRecord<String, String>> debits = awaitCommands(commands, saga, "DebitAccount.v1", 1);
        // exactly one, even after the topic is settled
        assertThat(settledRecords(commands, saga, "DebitAccount.v1")).hasSize(1);
        ConsumerRecord<String, String> debit = debits.getFirst();
        assertThat(debit.key()).isEqualTo(a.source());
        Map<String, Object> payload = json(debit.value());
        assertThat(payload).containsOnlyKeys("operationId", "sagaId", "accountNumber", "requestedBy", "amount",
                "currency", "entryType", "description");
        assertThat(payload.get("operationId")).isEqualTo(op(id, "debit").toString());
        assertThat(payload.get("sagaId")).isEqualTo(id.toString());
        assertThat(payload.get("accountNumber")).isEqualTo(a.source());
        assertThat(payload.get("requestedBy")).isEqualTo(a.sender().toString());
        assertThat(payload.get("amount")).isEqualTo("100.00");
        assertThat(payload.get("currency")).isEqualTo("ARS");
        assertThat(payload.get("entryType")).isEqualTo("TRANSFER_OUT");
        assertThat(payload.get("description")).isEqualTo("rent");
        assertEnvelope(debit, "DebitAccount.v1", corr, null, REPLIES);
        // a PENDING transfer has no credit yet
        assertThat(recordsOf(commands, saga, "CreditAccount.v1")).isEmpty();
        assertThat(status(id)).isEqualTo("PENDING");
    }

    // D-004-01: up to 2 decimals, padded to scale 2 without rounding; commands carry the strict format
    @ParameterizedTest
    @ValueSource(strings = {"10", "10.5", "10.50", "1000000.00", "0.01"})
    void createTransfer_acceptedAmountFormats_areSentPaddedToTwoDecimals(String amount) throws Exception {
        Accounts a = accounts();
        KafkaTestConsumer commands = consumer(COMMANDS);

        MvcResult result = postTransfer(a.sender(), null, transferBody(a.source(), a.destination(), "\"" + amount + "\"", null));

        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        UUID id = UUID.fromString((String) body(result).get("id"));
        Saga saga = new Saga(id, a.sender(), a.receiver(), a.source(), a.destination(), "x");
        Map<String, Object> payload = json(awaitCommands(commands, saga, "DebitAccount.v1", 1).getFirst().value());
        assertThat(payload.get("amount")).isEqualTo(new java.math.BigDecimal(amount).setScale(2).toPlainString());
        // D-004-02: description is optional
        assertThat(payload.get("description")).isNull();
        Map<String, Object> view = body(getJson("/api/transfers/" + id, a.sender()));
        assertThat(view.get("amount")).isEqualTo(new java.math.BigDecimal(amount).setScale(2).toPlainString());
    }

    // ------------------------------------------------------------------ AC-004-02 + D-004-01 / D-004-02

    private void assertRejectedWithNothingPublished(MvcResult result, int status, String code, int transfersBefore,
                                                    int outboxBefore) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(status);
        assertThat(body(result).get("errorCode")).isEqualTo(code);
        assertThat(result.getResponse().getHeader("Location")).isNull();
        assertThat(count("transfer")).isEqualTo(transfersBefore);
        awaitOutboxDrained();
        assertThat(count("outbox_message")).isEqualTo(outboxBefore);
    }

    // AC-004-02 (1: body) with D-004-01 amounts
    @ParameterizedTest
    @ValueSource(strings = {"\"0\"", "\"0.00\"", "\"-5\"", "\"-0.01\"", "\"10.123\"", "\"10.001\"", "\"1000000.01\"",
            "\"abc\"", "\"1e3\"", "\"\"", "\" \"", "\"1,5\"", "\"+5\"", "100", "100.50", "null", "true", "{}", "[]"})
    void createTransfer_invalidAmount_returns400ValidationErrorAndPublishesNothing(String amountLiteral) throws Exception {
        Accounts a = accounts();
        int transfers = count("transfer");
        int outbox = count("outbox_message");

        MvcResult result = postTransfer(a.sender(), null, transferBody(a.source(), a.destination(), amountLiteral, "x"));

        assertRejectedWithNothingPublished(result, 400, "VALIDATION_ERROR", transfers, outbox);
    }

    // AC-004-02 (1): missing amount, missing/blank accounts, malformed body, empty body
    @ParameterizedTest
    @ValueSource(strings = {"{}", "", "not json", "{\"sourceAccountNumber\":\"\",\"destinationAccountNumber\":\"2\",\"amount\":\"1.00\"}",
            "{\"sourceAccountNumber\":\"1\",\"amount\":\"1.00\"}",
            "{\"destinationAccountNumber\":\"1\",\"amount\":\"1.00\"}",
            "{\"sourceAccountNumber\":\"1\",\"destinationAccountNumber\":\"2\"}",
            "{\"sourceAccountNumber\":123,\"destinationAccountNumber\":\"2\",\"amount\":\"1.00\"}"})
    void createTransfer_invalidBody_returns400ValidationErrorAndPublishesNothing(String body) throws Exception {
        int transfers = count("transfer");
        int outbox = count("outbox_message");

        MvcResult result = postTransfer(UUID.randomUUID(), null, body);

        assertRejectedWithNothingPublished(result, 400, "VALIDATION_ERROR", transfers, outbox);
    }

    // D-004-02
    @Test
    void createTransfer_descriptionLongerThan140_returns400_and140IsAccepted() throws Exception {
        Accounts a = accounts();
        int transfers = count("transfer");
        int outbox = count("outbox_message");

        MvcResult tooLong = postTransfer(a.sender(), null,
                transferBody(a.source(), a.destination(), "\"1.00\"", "x".repeat(141)));
        assertRejectedWithNothingPublished(tooLong, 400, "VALIDATION_ERROR", transfers, outbox);

        MvcResult ok = postTransfer(a.sender(), null,
                transferBody(a.source(), a.destination(), "\"1.00\"", "x".repeat(140)));
        assertThat(ok.getResponse().getStatus()).isEqualTo(202);
        UUID id = UUID.fromString((String) body(ok).get("id"));
        assertThat((String) body(getJson("/api/transfers/" + id, a.sender())).get("description")).hasSize(140);
    }

    // AC-004-02 (2): source not in the replica / not owned by the caller -> 404, identical in both cases
    @Test
    void createTransfer_unknownOrForeignSource_returns404AccountNotFoundIdentically() throws Exception {
        Accounts a = accounts();
        int transfers = count("transfer");
        int outbox = count("outbox_message");

        MvcResult unknown = postTransfer(a.sender(), null,
                transferBody(newAccountNumber(), a.destination(), "\"1.00\"", null));
        MvcResult foreign = postTransfer(a.receiver(), null,
                transferBody(a.source(), a.destination(), "\"1.00\"", null));

        assertRejectedWithNothingPublished(unknown, 404, "ACCOUNT_NOT_FOUND", transfers, outbox);
        assertRejectedWithNothingPublished(foreign, 404, "ACCOUNT_NOT_FOUND", transfers, outbox);
        Map<String, Object> u = body(unknown);
        Map<String, Object> f = body(foreign);
        assertThat(f).isEqualTo(u);
    }

    // AC-004-02 (3)
    @Test
    void createTransfer_unknownDestination_returns404DestinationNotFound() throws Exception {
        Accounts a = accounts();
        int transfers = count("transfer");
        int outbox = count("outbox_message");

        MvcResult result = postTransfer(a.sender(), null,
                transferBody(a.source(), newAccountNumber(), "\"1.00\"", null));

        assertRejectedWithNothingPublished(result, 404, "DESTINATION_NOT_FOUND", transfers, outbox);
    }

    // AC-004-02 (4)
    @Test
    void createTransfer_sameAccount_returns422SameAccount() throws Exception {
        Accounts a = accounts();
        int transfers = count("transfer");
        int outbox = count("outbox_message");

        MvcResult result = postTransfer(a.sender(), null, transferBody(a.source(), a.source(), "\"1.00\"", null));

        assertRejectedWithNothingPublished(result, 422, "SAME_ACCOUNT", transfers, outbox);
    }

    // AC-004-02 (5)
    @Test
    void createTransfer_differentCurrencies_returns422CurrencyMismatch() throws Exception {
        UUID sender = UUID.randomUUID();
        String ars = openAccount(sender, "ARS");
        String usd = openAccount(UUID.randomUUID(), "USD");
        int transfers = count("transfer");
        int outbox = count("outbox_message");

        MvcResult result = postTransfer(sender, null, transferBody(ars, usd, "\"1.00\"", null));

        assertRejectedWithNothingPublished(result, 422, "CURRENCY_MISMATCH", transfers, outbox);
    }

    // AC-004-02: validation order 1 -> 2 -> 3 -> 4 -> 5
    @Test
    void createTransfer_validationOrder_firstFailingRuleWins() throws Exception {
        UUID sender = UUID.randomUUID();
        String ars = openAccount(sender, "ARS");
        String usd = openAccount(UUID.randomUUID(), "USD");
        String unknown = newAccountNumber();
        String otherUsersAccount = openAccount(UUID.randomUUID(), "ARS");

        // body (1) before source (2): invalid amount AND unknown source
        assertThat(postTransfer(sender, null, transferBody(unknown, unknown, "\"0\"", null)).getResponse().getStatus())
                .isEqualTo(400);
        // source (2) before destination (3): not mine AND destination unknown
        assertThat(body(postTransfer(sender, null, transferBody(otherUsersAccount, unknown, "\"1.00\"", null)))
                .get("errorCode")).isEqualTo("ACCOUNT_NOT_FOUND");
        // source (2) before same account (4): same account number but not mine
        assertThat(body(postTransfer(sender, null, transferBody(otherUsersAccount, otherUsersAccount, "\"1.00\"", null)))
                .get("errorCode")).isEqualTo("ACCOUNT_NOT_FOUND");
        // destination (3) before currency (5)
        assertThat(body(postTransfer(sender, null, transferBody(ars, unknown, "\"1.00\"", null)))
                .get("errorCode")).isEqualTo("DESTINATION_NOT_FOUND");
        // currency mismatch is reachable only when everything before passes
        assertThat(body(postTransfer(sender, null, transferBody(ars, usd, "\"1.00\"", null)))
                .get("errorCode")).isEqualTo("CURRENCY_MISMATCH");
    }

    // funds are not checked here: accounts-service decides
    @Test
    void createTransfer_aboveAnyBalance_isStillAccepted() throws Exception {
        Accounts a = accounts();

        assertThat(postTransfer(a.sender(), null, transferBody(a.source(), a.destination(), "\"1000000.00\"", null))
                .getResponse().getStatus()).isEqualTo(202);
    }

    // ------------------------------------------------------------------ security

    @Test
    void endpoints_withoutUserIdHeader_return401() throws Exception {
        Accounts a = accounts();
        int transfers = count("transfer");

        assertThat(postTransfer(null, null, transferBody(a.source(), a.destination(), "\"1.00\"", null))
                .getResponse().getStatus()).isEqualTo(401);
        assertThat(getJson("/api/transfers/" + UUID.randomUUID(), null).getResponse().getStatus()).isEqualTo(401);
        assertThat(getJson("/api/transfers", null).getResponse().getStatus()).isEqualTo(401);
        assertThat(count("transfer")).isEqualTo(transfers);
    }

    @Test
    void endpoints_withInvalidUserIdHeader_return401() throws Exception {
        MvcResult result = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/api/transfers").header("X-User-Id", "not-a-uuid")).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
    }

    // ------------------------------------------------------------------ AC-004-11

    // AC-004-11
    @Test
    void getTransfer_visibleToSenderAndReceiver_and404ForThirdUserIdenticalToMissing() throws Exception {
        Accounts a = accounts();
        UUID id = UUID.fromString((String) body(postTransfer(a.sender(), null,
                transferBody(a.source(), a.destination(), "\"100.00\"", "rent"))).get("id"));

        MvcResult bySender = getJson("/api/transfers/" + id, a.sender());
        MvcResult byReceiver = getJson("/api/transfers/" + id, a.receiver());
        MvcResult byThird = getJson("/api/transfers/" + id, UUID.randomUUID());
        MvcResult missing = getJson("/api/transfers/" + UUID.randomUUID(), UUID.randomUUID());
        MvcResult malformed = getJson("/api/transfers/not-a-uuid", a.sender());

        assertThat(bySender.getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> view = body(bySender);
        // exactly the documented fields: no requestedBy / owner ids / internals
        assertThat(view).containsOnlyKeys("id", "sourceAccountNumber", "destinationAccountNumber", "amount",
                "currency", "description", "status", "failureReason", "createdAt", "updatedAt");
        assertThat(view.get("id")).isEqualTo(id.toString());
        assertThat(view.get("sourceAccountNumber")).isEqualTo(a.source());
        assertThat(view.get("destinationAccountNumber")).isEqualTo(a.destination());
        assertThat(view.get("amount")).isEqualTo("100.00");
        assertThat(view.get("currency")).isEqualTo("ARS");
        assertThat(view.get("description")).isEqualTo("rent");
        assertThat(view.get("status")).isEqualTo("PENDING");
        assertThat(view.get("failureReason")).isNull();
        assertThat(byReceiver.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(byReceiver)).isEqualTo(view);
        assertThat(byThird.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(byThird).get("errorCode")).isEqualTo("TRANSFER_NOT_FOUND");
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        // identical apart from the echoed request path ("instance")
        Map<String, Object> thirdBody = new java.util.HashMap<>(body(byThird));
        Map<String, Object> missingBody = new java.util.HashMap<>(body(missing));
        thirdBody.remove("instance");
        missingBody.remove("instance");
        assertThat(thirdBody).isEqualTo(missingBody);
        assertThat(malformed.getResponse().getStatus()).isEqualTo(404);
        assertThat(byThird.getResponse().getContentAsString())
                .doesNotContain(a.sender().toString(), a.receiver().toString(), a.source(), a.destination());
    }

    @Test
    void listTransfers_senderAndReceiverSeeIt_newestFirst_thirdUserSeesNothing_sizeCapped() throws Exception {
        Accounts a = accounts();
        UUID first = UUID.fromString((String) body(postTransfer(a.sender(), null,
                transferBody(a.source(), a.destination(), "\"1.00\"", null))).get("id"));
        UUID second = UUID.fromString((String) body(postTransfer(a.sender(), null,
                transferBody(a.source(), a.destination(), "\"2.00\"", null))).get("id"));

        for (UUID user : List.of(a.sender(), a.receiver())) {
            Map<String, Object> page = body(getJson("/api/transfers?page=0&size=20", user));
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> content = (List<Map<String, Object>>) page.get("content");
            assertThat(content).extracting(m -> m.get("id")).containsExactly(second.toString(), first.toString());
        }
        @SuppressWarnings("unchecked")
        List<Object> none = (List<Object>) body(getJson("/api/transfers", UUID.randomUUID())).get("content");
        assertThat(none).isEmpty();
        // size is capped at 100
        Map<String, Object> huge = body(getJson("/api/transfers?size=100000", a.sender()));
        assertThat(((Number) huge.get("size")).intValue()).isLessThanOrEqualTo(100);
        // paging
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> p1 = (List<Map<String, Object>>) body(getJson("/api/transfers?page=1&size=1", a.sender())).get("content");
        assertThat(p1).extracting(m -> m.get("id")).containsExactly(first.toString());
        assertThat(Set.of(first, second)).hasSize(2);
    }
}
