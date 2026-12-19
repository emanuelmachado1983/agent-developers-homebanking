package com.homebanking.cards.it;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Requesting the card, the merchants and the security basics (AC-016-01, AC-016-02, AC-016-10). */
class CardsRequestIntegrationTest extends CardsIntegrationTestSupport {

    // AC-016-01
    @Test
    void requestCard_withAnArsAccount_returns201WithLocationAndTheCardBody() throws Exception {
        UUID owner = UUID.randomUUID();
        openAccount(owner, "ARS");

        MvcResult result = postJson("/api/cards", owner, null);

        assertThat(status(result)).isEqualTo(201);
        Map<String, Object> card = body(result);
        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/api/cards/" + card.get("id"));
        assertThat(card).containsOnlyKeys("id", "last4", "currency", "status", "creditLimit", "debt",
                "availableCredit", "unbilledAmount", "issuedAt", "currentPeriodStart", "nextClosingAt",
                "lastStatement");
        assertThat(card.get("last4")).asString().matches("[0-9]{4}");
        assertThat(card.get("currency")).isEqualTo("ARS");
        assertThat(card.get("status")).isEqualTo("ACTIVE");
        assertThat(card.get("creditLimit")).isEqualTo("500000.00");
        assertThat(card.get("debt")).isEqualTo("0.00");
        assertThat(card.get("availableCredit")).isEqualTo("500000.00");
        assertThat(card.get("unbilledAmount")).isEqualTo("0.00");
        assertThat(card.get("lastStatement")).isNull();
        Instant issuedAt = Instant.parse((String) card.get("issuedAt"));
        assertThat(Instant.parse((String) card.get("currentPeriodStart"))).isEqualTo(issuedAt);
        assertThat(Instant.parse((String) card.get("nextClosingAt"))).isEqualTo(issuedAt.plus(CYCLE));
        // no card number, CVV, expiry or owner is ever exposed or stored
        assertThat(result.getResponse().getContentAsString()).doesNotContain(owner.toString())
                .doesNotContainIgnoringCase("cvv").doesNotContainIgnoringCase("expir")
                .doesNotContainIgnoringCase("pan");
        assertThat(jdbc.queryForList("select column_name from information_schema.columns "
                + "where lower(table_name) = 'card'", String.class)).extracting(String::toLowerCase)
                .doesNotContain("cvv", "number", "pan", "expiry", "card_number");
    }

    // AC-016-01
    @Test
    void requestCard_withoutAnyAccount_returns422ArsAccountRequired_andStoresNothing() throws Exception {
        UUID owner = UUID.randomUUID();
        int before = count("card");

        MvcResult result = postJson("/api/cards", owner, null);

        assertThat(status(result)).isEqualTo(422);
        assertThat(errorCode(result)).isEqualTo("ARS_ACCOUNT_REQUIRED");
        assertThat(count("card")).isEqualTo(before);
    }

    // AC-016-01: only a USD account does not count; an ARS account of someone else neither
    @Test
    void requestCard_withOnlyAUsdAccount_orAnotherUsersArsAccount_returns422() throws Exception {
        UUID usdOnly = UUID.randomUUID();
        openAccount(usdOnly, "USD");
        openAccount(UUID.randomUUID(), "ARS");
        int before = count("card");

        MvcResult result = postJson("/api/cards", usdOnly, null);

        assertThat(status(result)).isEqualTo(422);
        assertThat(errorCode(result)).isEqualTo("ARS_ACCOUNT_REQUIRED");
        assertThat(count("card")).isEqualTo(before);
    }

    // AC-016-01
    @Test
    void requestCard_aSecondTime_returns409CardAlreadyExists_andStillOneCard() throws Exception {
        CardRef card = newCard();

        MvcResult second = postJson("/api/cards", card.owner(), null);

        assertThat(status(second)).isEqualTo(409);
        assertThat(errorCode(second)).isEqualTo("CARD_ALREADY_EXISTS");
        assertThat(jdbc.queryForObject("select count(*) from card where owner_id = ?", Integer.class, card.owner()))
                .isEqualTo(1);
    }

    // AC-016-01: two (and more) parallel requests -> exactly one 201, the others 409
    @Test
    void requestCard_parallel_exactlyOne201AndTheRest409() throws Exception {
        for (int threads : new int[]{2, 8}) {
            UUID owner = UUID.randomUUID();
            openAccount(owner, "ARS");
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            try {
                for (int i = 0; i < threads; i++) {
                    futures.add(pool.submit(() -> {
                        ready.countDown();
                        go.await();
                        return status(mvc.perform(post("/api/cards").header("X-User-Id", owner.toString()))
                                .andReturn());
                    }));
                }
                ready.await();
                go.countDown();
                List<Integer> statuses = new ArrayList<>();
                for (Future<Integer> f : futures) {
                    statuses.add(f.get());
                }

                assertThat(statuses).as("threads=" + threads).containsOnlyOnce(201);
                assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(threads - 1);
            } finally {
                pool.shutdownNow();
            }
            assertThat(jdbc.queryForObject("select count(*) from card where owner_id = ?", Integer.class, owner))
                    .isEqualTo(1);
        }
    }

    // AC-016-01 / AC-016-10: GET /api/cards is the caller's card only
    @Test
    void listCards_returnsTheCallersCardOrAnEmptyList() throws Exception {
        CardRef mine = newCard();
        CardRef other = newCard();
        UUID nobody = UUID.randomUUID();

        MvcResult own = getJson("/api/cards", mine.owner());
        MvcResult none = getJson("/api/cards", nobody);

        assertThat(status(own)).isEqualTo(200);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) body(own).get("items");
        assertThat(items).hasSize(1);
        assertThat(items.getFirst().get("id")).isEqualTo(mine.id().toString());
        assertThat(own.getResponse().getContentAsString()).doesNotContain(other.id().toString());
        assertThat(status(none)).isEqualTo(200);
        assertThat(body(none).get("items")).isEqualTo(List.of());
    }

    // AC-016-02: the catalog as configured, ordered by name
    @Test
    void merchants_areTheConfiguredCatalogOrderedByName() throws Exception {
        MvcResult result = getJson("/api/cards/merchants", UUID.randomUUID());

        assertThat(status(result)).isEqualTo(200);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> merchants = (List<Map<String, Object>>) body(result).get("merchants");
        assertThat(merchants).extracting(m -> m.get("name")).containsExactly("Casa Bistro", "Green Pharmacy",
                "North Fuel", "Pixel Store", "Skyway Travel", "Streamly", "Thread & Co.", "Urban Market");
        assertThat(merchants).allSatisfy(m -> assertThat(m).containsOnlyKeys("id", "name", "category"));
        assertThat(merchants).extracting(m -> m.get("id") + ":" + m.get("category")).containsExactly(
                "casa-bistro:RESTAURANT", "green-pharmacy:HEALTH", "north-fuel:FUEL", "pixel-store:ELECTRONICS",
                "skyway-travel:TRAVEL", "streamly:ENTERTAINMENT", "thread-and-co:CLOTHING",
                "urban-market:SUPERMARKET");
    }

    // AC-016-13 (service side): a missing X-User-Id is a 401 on every endpoint
    @ParameterizedTest
    @CsvSource({
            "GET,/api/cards/merchants", "POST,/api/cards", "GET,/api/cards",
            "GET,/api/cards/3f2504e0-4f89-11d3-9a0c-0305e82c3301",
            "POST,/api/cards/3f2504e0-4f89-11d3-9a0c-0305e82c3301/purchases",
            "GET,/api/cards/3f2504e0-4f89-11d3-9a0c-0305e82c3301/purchases",
            "GET,/api/cards/3f2504e0-4f89-11d3-9a0c-0305e82c3301/statements",
            "GET,/api/cards/3f2504e0-4f89-11d3-9a0c-0305e82c3301/statements/1",
            "POST,/api/cards/3f2504e0-4f89-11d3-9a0c-0305e82c3301/payments",
            "GET,/api/cards/3f2504e0-4f89-11d3-9a0c-0305e82c3301/payments",
            "GET,/api/cards/3f2504e0-4f89-11d3-9a0c-0305e82c3301/payments/3f2504e0-4f89-11d3-9a0c-0305e82c3301"})
    void missingUserId_returns401_onEveryEndpoint(String method, String path) throws Exception {
        var request = method.equals("POST")
                ? post(path).contentType(MediaType.APPLICATION_JSON).content("{}")
                : get(path);

        MvcResult result = mvc.perform(request).andReturn();

        assertThat(status(result)).isEqualTo(401);
        assertThat(errorCode(result)).isEqualTo("UNAUTHORIZED");
    }

    // AC-016-13: the 401 does not create anything
    @Test
    void requestCard_withoutUserId_createsNothing() throws Exception {
        int before = count("card");

        mvc.perform(post("/api/cards"));

        assertThat(count("card")).isEqualTo(before);
    }
}
