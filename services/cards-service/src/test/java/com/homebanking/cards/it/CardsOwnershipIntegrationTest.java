package com.homebanking.cards.it;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** AC-016-10: another user's card, purchase, statement or payment is a 404 identical to a missing one. */
class CardsOwnershipIntegrationTest extends CardsIntegrationTestSupport {

    private MvcResult call(String method, String path, UUID user, String body) throws Exception {
        MockHttpServletRequestBuilder request = method.equals("POST") ? post(path).contentType(MediaType.APPLICATION_JSON)
                .content(body) : get(path);
        request.header("X-User-Id", user.toString());
        return mvc.perform(request).andReturn();
    }

    // AC-016-10
    @Test
    void everyEndpoint_onAnotherUsersCard_is404IdenticalToAMissingCard() throws Exception {
        CardRef victim = newCard();
        buy(victim, "5000.00", 1);
        closeAt(victim.closingAt(1));
        clockAt(victim.closingAt(1).plus(HOUR));
        Pay pay = payNow(victim, "100.00");
        CardRef attacker = newCard();
        UUID missing = UUID.randomUUID();
        UUID purchaseId = UUID.fromString((String) content(body(getJson("/api/cards/" + victim.id() + "/purchases",
                victim.owner()))).getFirst().get("id"));

        List<String[]> calls = List.of(
                new String[]{"GET", "", ""},
                new String[]{"POST", "/purchases", purchaseBody("urban-market", "\"10.00\"", "1")},
                new String[]{"GET", "/purchases", ""},
                new String[]{"GET", "/statements", ""},
                new String[]{"GET", "/statements/1", ""},
                new String[]{"POST", "/payments", paymentBody(attacker.account(), "\"10.00\"")},
                new String[]{"GET", "/payments", ""},
                new String[]{"GET", "/payments/" + pay.id(), ""});
        for (String[] c : calls) {
            MvcResult foreign = call(c[0], "/api/cards/" + victim.id() + c[1], attacker.owner(), c[2]);
            MvcResult absent = call(c[0], "/api/cards/" + missing + c[1], attacker.owner(), c[2]);

            assertThat(status(foreign)).as(c[0] + " " + c[1]).isEqualTo(404);
            assertThat(errorCode(foreign)).isEqualTo("CARD_NOT_FOUND");
            assertThat(errorBody(foreign)).as(c[0] + " " + c[1]).isEqualTo(errorBody(absent));
            assertThat(foreign.getResponse().getContentAsString()).doesNotContain(victim.owner().toString())
;
        }
        assertThat(purchaseId).isNotNull();
        // nothing was created by the foreign POSTs
        assertThat(jdbc.queryForObject("select count(*) from purchase where card_id = ?", Integer.class, victim.id()))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from card_payment where card_id = ?", Integer.class,
                victim.id())).isEqualTo(1);
    }

    // AC-016-10: a child resource of my own card that belongs to nobody I can see is a plain 404
    @Test
    void paymentOfAnotherUsersCard_requestedThroughMyOwnCard_is404IdenticalToAMissingPayment() throws Exception {
        CardRef victim = newCard();
        buy(victim, "5000.00", 1);
        closeAt(victim.closingAt(1));
        clockAt(victim.closingAt(1).plus(HOUR));
        Pay victimPay = payNow(victim, "100.00");
        CardRef mine = newCard();

        MvcResult foreign = getJson("/api/cards/" + mine.id() + "/payments/" + victimPay.id(), mine.owner());
        MvcResult absent = getJson("/api/cards/" + mine.id() + "/payments/" + UUID.randomUUID(), mine.owner());

        assertThat(status(foreign)).isEqualTo(404);
        assertThat(errorCode(foreign)).isEqualTo("CARD_PAYMENT_NOT_FOUND");
        assertThat(errorBody(foreign)).isEqualTo(errorBody(absent));
    }

    // AC-016-10: my own card's unknown statement is a 404 STATEMENT_NOT_FOUND, equal for any caller of an own card
    @Test
    void anotherUsersPaymentAccount_isAnAccountNotFound_identicalToAMissingOne() throws Exception {
        CardRef victim = newCard();
        CardRef mine = newCard();
        buy(mine, "5000.00", 1);
        closeAt(mine.closingAt(1));

        MvcResult foreign = postPayment(mine, mine.owner(), null, paymentBody(victim.account(), "\"10.00\""));
        MvcResult absent = postPayment(mine, mine.owner(), null, paymentBody("9999999999", "\"10.00\""));

        assertThat(status(foreign)).isEqualTo(404);
        assertThat(errorCode(foreign)).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(errorBody(foreign)).isEqualTo(errorBody(absent));
    }

    // AC-016-10: the list endpoints only ever show the caller's own data
    @Test
    void lists_neverContainAnotherUsersData() throws Exception {
        CardRef a = newCard();
        CardRef b = newCard();
        buy(a, "111.00", 1);
        buy(b, "222.00", 1);
        closeAt(a.closingAt(1));
        closeAt(b.closingAt(1));

        for (String path : List.of("/purchases", "/statements")) {
            Map<String, Object> mine = body(getJson("/api/cards/" + a.id() + path, a.owner()));
            assertThat(content(mine)).hasSize(1);
            assertThat(mine.toString()).doesNotContain(b.id().toString()).doesNotContain(b.owner().toString());
        }
        assertThat(body(getJson("/api/cards", a.owner())).toString()).doesNotContain(b.id().toString());
    }

    // AC-016-10: a malformed card id is a plain 404, not a 500
    @Test
    void malformedCardId_is404CardNotFound() throws Exception {
        UUID user = UUID.randomUUID();

        for (String path : List.of("/api/cards/not-a-uuid", "/api/cards/123/purchases", "/api/cards/x/statements/1",
                "/api/cards/x/payments", "/api/cards/x/payments/y")) {
            MvcResult result = getJson(path, user);
            assertThat(status(result)).as(path).isEqualTo(404);
            assertThat(errorCode(result)).isEqualTo("CARD_NOT_FOUND");
        }
    }
}
