package com.homebanking.payments.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentsRestIntegrationTest extends PaymentsIntegrationTestSupport {

    // AC-012-01
    @Test
    void validPost_returns202WithLocation_savesPendingWithBillerNameCopied_andSendsExactlyOneDebitCommand()
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        String corr = UUID.randomUUID().toString();

        MvcResult result = postPayment(owner, corr,
                paymentBody(account, "northern-electric", "00123456", "\"15000.00\""));

        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        Map<String, Object> accepted = body(result);
        assertThat(accepted).containsOnlyKeys("id", "status");
        assertThat(accepted.get("status")).isEqualTo("PENDING");
        UUID id = UUID.fromString((String) accepted.get("id"));
        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/api/payments/" + id);
        Pay pay = new Pay(id, owner, account, corr);

        assertThat(status(id)).isEqualTo("PENDING");
        assertThat(stepAttempts(id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select biller_name from payment where id = ?", String.class, id))
                .isEqualTo("Northern Electric");
        List<ConsumerRecord<String, String>> sent = settledRecords(commands, pay);
        assertThat(sent).hasSize(1);
        ConsumerRecord<String, String> command = sent.getFirst();
        assertThat(command.key()).isEqualTo(account);
        Map<String, Object> payload = json(command.value());
        assertThat(payload).containsOnlyKeys("operationId", "sagaId", "accountNumber", "requestedBy", "amount",
                "currency", "entryType", "description");
        assertThat(payload.get("operationId")).isEqualTo(op(id).toString());
        assertThat(payload.get("sagaId")).isEqualTo(id.toString());
        assertThat(payload.get("accountNumber")).isEqualTo(account);
        assertThat(payload.get("requestedBy")).isEqualTo(owner.toString());
        assertThat(payload.get("amount")).isEqualTo("15000.00");
        assertThat(payload.get("currency")).isEqualTo("ARS");
        assertThat(payload.get("entryType")).isEqualTo("PAYMENT_DEBIT");
        assertThat(payload.get("description")).isEqualTo("Northern Electric 00123456");
        var headers = KafkaTestConsumer.headers(command);
        assertThat(headers.get("messageType")).isEqualTo("DebitAccount.v1");
        assertThat(headers.get("correlationId")).isEqualTo(corr);
        assertThat(headers.get("replyTo")).isEqualTo(REPLIES);
    }

    // AC-012-02: 400s on the amount
    @ParameterizedTest
    @ValueSource(strings = {"\"10.001\"", "15000.00", "\"0.00\"", "\"1000000.01\"", "\"-1.00\"", "\"abc\"", "\"\"",
            "null"})
    void invalidAmount_returns400AndPublishesNothing(String amount) throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        int payments = count("payment");
        int outbox = outboxRows();

        MvcResult result = postPayment(owner, null, paymentBody(account, "northern-electric", "00123456", amount));

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(result).get("errorCode")).isEqualTo("VALIDATION_ERROR");
        assertThat(count("payment")).isEqualTo(payments);
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-012-02: 400s on the customer reference
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "1234567890123456789012345678901"})
    void invalidCustomerReferenceLength_returns400AndPublishesNothing(String reference) throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        int payments = count("payment");
        int outbox = outboxRows();

        MvcResult result = postPayment(owner, null,
                paymentBody(account, "northern-electric", reference, "\"10.00\""));

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(result).get("errorCode")).isEqualTo("VALIDATION_ERROR");
        assertThat(count("payment")).isEqualTo(payments);
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-012-02
    @Test
    void missingFieldsAndWrongTypes_return400() throws Exception {
        UUID owner = UUID.randomUUID();
        assertThat(postPayment(owner, null, "{\"customerReference\":\"00123456\",\"amount\":\"10.00\"}")
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(postPayment(owner, null, "not json").getResponse().getStatus()).isEqualTo(400);
        assertThat(postPayment(owner, null, "{\"accountNumber\":\"1\",\"billerId\":\"northern-electric\","
                + "\"customerReference\":12345678,\"amount\":\"10.00\"}").getResponse().getStatus()).isEqualTo(400);
    }

    // AC-012-02: 404, identical for another user's account and a missing one
    @Test
    void accountOfAnotherUserOrMissing_returnsTheSame404AndPublishesNothing() throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        int outbox = outboxRows();

        MvcResult notOwned = postPayment(UUID.randomUUID(), null,
                paymentBody(account, "northern-electric", "00123456", "\"10.00\""));
        MvcResult missing = postPayment(owner, null,
                paymentBody("9999999999", "northern-electric", "00123456", "\"10.00\""));

        assertThat(notOwned.getResponse().getStatus()).isEqualTo(404);
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(notOwned)).isEqualTo(body(missing));
        assertThat(body(notOwned).get("errorCode")).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-012-02
    @Test
    void unknownBiller_returns422BillerNotFound() throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        int outbox = outboxRows();

        MvcResult result = postPayment(owner, null, paymentBody(account, "nobody", "00123456", "\"10.00\""));

        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(result).get("errorCode")).isEqualTo("BILLER_NOT_FOUND");
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-012-02
    @Test
    void currencyDifferentFromTheBillers_returns422CurrencyMismatch_inBothDirections() throws Exception {
        UUID owner = UUID.randomUUID();
        String ars = openAccount(owner, "ARS");
        String usd = openAccount(owner, "USD");
        int outbox = outboxRows();

        MvcResult arsToUsdBiller = postPayment(owner, null,
                paymentBody(ars, "atlas-insurance", "POL-1234567", "\"10.00\""));
        MvcResult usdToArsBiller = postPayment(owner, null,
                paymentBody(usd, "northern-electric", "00123456", "\"10.00\""));

        assertThat(arsToUsdBiller.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(arsToUsdBiller).get("errorCode")).isEqualTo("CURRENCY_MISMATCH");
        assertThat(usdToArsBiller.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(usdToArsBiller).get("errorCode")).isEqualTo("CURRENCY_MISMATCH");
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-012-02: the whole reference must match
    @ParameterizedTest
    @ValueSource(strings = {"1234567", "1234567890123", "abc12345678", "12345678x", "1234 5678"})
    void referenceThatDoesNotMatchTheWholePattern_returns422(String reference) throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        int outbox = outboxRows();

        MvcResult result = postPayment(owner, null,
                paymentBody(account, "northern-electric", reference, "\"10.00\""));

        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(result).get("errorCode")).isEqualTo("INVALID_CUSTOMER_REFERENCE");
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-012-02: surrounding spaces are trimmed; the trimmed value is stored and used
    @Test
    void referenceWithSurroundingSpaces_isAcceptedAndStoredTrimmed() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");

        MvcResult result = postPayment(owner, null,
                paymentBody(account, "northern-electric", "  00123456  ", "\"10.5\""));

        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        UUID id = UUID.fromString((String) body(result).get("id"));
        assertThat(jdbc.queryForObject("select customer_reference from payment where id = ?", String.class, id))
                .isEqualTo("00123456");
        Pay pay = new Pay(id, owner, account, "x");
        assertThat(json(awaitCommands(commands, pay, 1).getFirst().value()))
                .containsEntry("description", "Northern Electric 00123456").containsEntry("amount", "10.50");
    }

    // AC-012-14: no X-User-Id
    @Test
    void withoutUserId_returns401() throws Exception {
        assertThat(postPayment(null, null, paymentBody("1", "northern-electric", "00123456", "\"1.00\""))
                .getResponse().getStatus()).isEqualTo(401);
        assertThat(getJson("/api/payments", null).getResponse().getStatus()).isEqualTo(401);
        assertThat(getJson("/api/payments/billers", null).getResponse().getStatus()).isEqualTo(401);
        assertThat(getJson("/api/payments/" + UUID.randomUUID(), null).getResponse().getStatus()).isEqualTo(401);
    }

    // AC-012-09
    @Test
    @SuppressWarnings("unchecked")
    void billers_returnsTheConfiguredCatalogOrderedByNameWithEveryField() throws Exception {
        MvcResult result = getJson("/api/payments/billers", UUID.randomUUID());

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        List<Map<String, Object>> billers = (List<Map<String, Object>>) body(result).get("billers");
        assertThat(billers).extracting(b -> b.get("name"))
                .containsExactly("Atlas Insurance", "Metro Gas", "Northern Electric");
        assertThat(billers.getFirst()).containsOnlyKeys("id", "name", "category", "currency", "referencePattern")
                .containsEntry("id", "atlas-insurance").containsEntry("category", "INSURANCE")
                .containsEntry("currency", "USD").containsEntry("referencePattern", "POL-\\d{7}");
        assertThat(billers.get(2)).containsEntry("referencePattern", "\\d{8,12}");
    }

    // AC-012-08
    @Test
    void detail_ownerSeesIt_otherUserAndUnknownAndMalformedIdGetTheSame404() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Pay pay = newPayment(commands);

        Map<String, Object> view = detail(pay);
        assertThat(view).containsOnlyKeys("id", "accountNumber", "currency", "billerId", "billerName",
                "customerReference", "amount", "status", "failureReason", "createdAt", "completedAt", "updatedAt");
        assertThat(view).containsEntry("status", "PENDING").containsEntry("amount", "15000.00")
                .containsEntry("billerId", "northern-electric").containsEntry("billerName", "Northern Electric")
                .containsEntry("customerReference", "00123456").containsEntry("currency", "ARS");
        assertThat(view.get("completedAt")).isNull();
        assertThat(view.get("failureReason")).isNull();

        MvcResult other = getJson("/api/payments/" + pay.id(), UUID.randomUUID());
        MvcResult unknown = getJson("/api/payments/" + UUID.randomUUID(), pay.owner());
        MvcResult malformed = getJson("/api/payments/not-a-uuid", pay.owner());
        assertThat(other.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(other).get("errorCode")).isEqualTo("PAYMENT_NOT_FOUND");
        Map<String, Object> a = new java.util.HashMap<>(body(other));
        Map<String, Object> b = new java.util.HashMap<>(body(unknown));
        Map<String, Object> c = new java.util.HashMap<>(body(malformed));
        a.remove("instance");
        b.remove("instance");
        c.remove("instance");
        assertThat(a).isEqualTo(b).isEqualTo(c);
    }

    // AC-012-08
    @Test
    @SuppressWarnings("unchecked")
    void list_showsOnlyTheCallersPayments_newestFirst_withPagingAndCap() throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        UUID stranger = UUID.randomUUID();
        String strangerAccount = openAccount(stranger, "ARS");
        postPayment(stranger, null, paymentBody(strangerAccount, "metro-gas", "1234567890", "\"1.00\""));
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            clock.advance(Duration.ofSeconds(1));
            ids.add((String) body(postPayment(owner, null,
                    paymentBody(account, "metro-gas", "1234567890", "\"" + (i + 1) + ".00\""))).get("id"));
        }

        Map<String, Object> page0 = body(getJson("/api/payments?page=0&size=2", owner));
        Map<String, Object> page1 = body(getJson("/api/payments?page=1&size=2", owner));

        assertThat(page0).containsEntry("page", 0).containsEntry("size", 2).containsEntry("totalElements", 3)
                .containsEntry("totalPages", 2);
        List<Map<String, Object>> first = (List<Map<String, Object>>) page0.get("content");
        List<Map<String, Object>> second = (List<Map<String, Object>>) page1.get("content");
        assertThat(first).extracting(p -> p.get("id")).containsExactly(ids.get(2), ids.get(1));
        assertThat(second).extracting(p -> p.get("id")).containsExactly(ids.get(0));
        assertThat(body(getJson("/api/payments?size=1000", owner))).containsEntry("size", 100);
        assertThat(getJson("/api/payments?size=0", owner).getResponse().getStatus()).isEqualTo(400);
        assertThat(getJson("/api/payments?page=-1", owner).getResponse().getStatus()).isEqualTo(400);
    }
}
