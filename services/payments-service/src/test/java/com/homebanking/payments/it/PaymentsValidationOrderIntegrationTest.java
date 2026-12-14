package com.homebanking.payments.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Validation order (1 body, 2 account, 3 biller, 4 currency, 5 reference), limits and paging tiebreak. */
class PaymentsValidationOrderIntegrationTest extends PaymentsIntegrationTestSupport {

    private String code(MvcResult r) throws Exception {
        return (String) body(r).get("errorCode");
    }

    // AC-012-02: step 1 (body) wins over everything after it
    @Test
    void invalidBody_winsOverNotOwnedAccount() throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        int outbox = outboxRows();

        MvcResult r = postPayment(UUID.randomUUID(), null,
                paymentBody(account, "nobody", "bad ref", "\"0.00\""));

        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(code(r)).isEqualTo("VALIDATION_ERROR");
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-012-02: step 2 (account) wins over unknown biller
    @Test
    void notOwnedAccount_winsOverUnknownBiller() throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");

        MvcResult r = postPayment(UUID.randomUUID(), null, paymentBody(account, "nobody", "x", "\"1.00\""));

        assertThat(r.getResponse().getStatus()).isEqualTo(404);
        assertThat(code(r)).isEqualTo("ACCOUNT_NOT_FOUND");
    }

    // AC-012-02: step 3 (biller) wins over currency and reference
    @Test
    void unknownBiller_winsOverBadReference() throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");

        MvcResult r = postPayment(owner, null, paymentBody(account, "nobody", "zzz", "\"1.00\""));

        assertThat(r.getResponse().getStatus()).isEqualTo(422);
        assertThat(code(r)).isEqualTo("BILLER_NOT_FOUND");
    }

    // AC-012-02: step 4 (currency) wins over step 5 (reference)
    @Test
    void currencyMismatch_winsOverBadReference() throws Exception {
        UUID owner = UUID.randomUUID();
        String usd = openAccount(owner, "USD");

        MvcResult r = postPayment(owner, null, paymentBody(usd, "northern-electric", "zzz", "\"1.00\""));

        assertThat(r.getResponse().getStatus()).isEqualTo(422);
        assertThat(code(r)).isEqualTo("CURRENCY_MISMATCH");
    }

    // AC-012-02: blank account / biller are 400
    @ParameterizedTest
    @ValueSource(strings = {"{\"accountNumber\":\"\",\"billerId\":\"northern-electric\",\"customerReference\":\"00123456\",\"amount\":\"1.00\"}",
            "{\"accountNumber\":\"0000000001\",\"billerId\":\"  \",\"customerReference\":\"00123456\",\"amount\":\"1.00\"}",
            "{\"accountNumber\":\"0000000001\",\"billerId\":\"northern-electric\",\"amount\":\"1.00\"}"})
    void blankOrMissingAccountOrBillerOrReference_returns400(String json) throws Exception {
        int outbox = outboxRows();

        MvcResult r = postPayment(UUID.randomUUID(), null, json);

        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(code(r)).isEqualTo("VALIDATION_ERROR");
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-012-02: a 30-character reference passes the length rule (422 only because of the pattern)
    @Test
    void thirtyCharacterReference_isNotALengthError() throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");

        MvcResult r = postPayment(owner, null,
                paymentBody(account, "northern-electric", "123456789012345678901234567890", "\"1.00\""));

        assertThat(r.getResponse().getStatus()).isEqualTo(422);
        assertThat(code(r)).isEqualTo("INVALID_CUSTOMER_REFERENCE");
    }

    // AC-012-02: the limits are inclusive: 0.01 and 1000000.00 are accepted
    @ParameterizedTest
    @ValueSource(strings = {"0.01", "1000000.00", "1000000", "5"})
    void amountAtTheLimits_isAccepted(String amount) throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");

        MvcResult r = postPayment(owner, null,
                paymentBody(account, "northern-electric", "00123456", "\"" + amount + "\""));

        assertThat(r.getResponse().getStatus()).isEqualTo(202);
        UUID id = UUID.fromString((String) body(r).get("id"));
        Pay pay = new Pay(id, owner, account, "x");
        Map<String, Object> payload = json(awaitCommands(commands, pay, 1).getFirst().value());
        assertThat(new java.math.BigDecimal((String) payload.get("amount")))
                .isEqualByComparingTo(new java.math.BigDecimal(amount));
        assertThat((String) payload.get("amount")).matches("\\d+\\.\\d{2}");
    }

    // AC-012-02 / AC-012-01: the biller name is copied, with the max description staying within 91 characters
    @Test
    void description_neverExceeds91Characters() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");

        MvcResult r = postPayment(owner, null,
                paymentBody(account, "northern-electric", "123456789012", "\"1.00\""));

        UUID id = UUID.fromString((String) body(r).get("id"));
        Map<String, Object> payload = json(
                awaitCommands(commands, new Pay(id, owner, account, "x"), 1).getFirst().value());
        assertThat((String) payload.get("description")).hasSizeLessThanOrEqualTo(91)
                .isEqualTo("Northern Electric 123456789012");
    }

    // AC-012-08: payments created at the same instant are paged deterministically, with no repeats or gaps
    @Test
    @SuppressWarnings("unchecked")
    void list_samecreatedAt_pagesWithoutRepeatsOrGaps() throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        Set<String> created = new HashSet<>();
        for (int i = 0; i < 5; i++) {
            created.add((String) body(postPayment(owner, null,
                    paymentBody(account, "metro-gas", "1234567890", "\"1.00\""))).get("id"));
        }

        Set<String> seen = new HashSet<>();
        List<String> order = new java.util.ArrayList<>();
        for (int page = 0; page < 3; page++) {
            Map<String, Object> p = body(getJson("/api/payments?page=" + page + "&size=2", owner));
            for (Map<String, Object> item : (List<Map<String, Object>>) p.get("content")) {
                order.add((String) item.get("id"));
                seen.add((String) item.get("id"));
            }
        }
        assertThat(order).hasSize(5);
        assertThat(seen).isEqualTo(created);
        // same request twice gives the same order
        List<String> again = new java.util.ArrayList<>();
        for (int page = 0; page < 3; page++) {
            Map<String, Object> p = body(getJson("/api/payments?page=" + page + "&size=2", owner));
            ((List<Map<String, Object>>) p.get("content")).forEach(i -> again.add((String) i.get("id")));
        }
        assertThat(again).isEqualTo(order);
    }

    // AC-012-08: a stranger sees an empty list, never the owner's payments
    @Test
    @SuppressWarnings("unchecked")
    void list_ofAUserWithoutPayments_isEmpty() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        newPayment(commands);

        Map<String, Object> p = body(getJson("/api/payments", UUID.randomUUID()));

        assertThat((List<Object>) p.get("content")).isEmpty();
        assertThat(p).containsEntry("totalElements", 0);
    }
}
