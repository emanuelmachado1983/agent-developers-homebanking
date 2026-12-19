package com.homebanking.gateway;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC-016 AC-016-13: /api/cards/** goes to cards-service, protected like the others. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class GatewayCardsRouteTest {

    static final FakeBackend USERS = new FakeBackend();
    static final FakeBackend ACCOUNTS = new FakeBackend();
    static final FakeBackend TRANSFERS = new FakeBackend();
    static final FakeBackend MOVEMENTS = new FakeBackend();
    static final FakeBackend PAYMENTS = new FakeBackend();
    static final FakeBackend LOANS = new FakeBackend();
    static final FakeBackend CARDS = new FakeBackend();

    @DynamicPropertySource
    static void backends(DynamicPropertyRegistry registry) {
        registry.add("USERS_URL", USERS::url);
        registry.add("ACCOUNTS_URL", ACCOUNTS::url);
        registry.add("TRANSFERS_URL", TRANSFERS::url);
        registry.add("MOVEMENTS_URL", MOVEMENTS::url);
        registry.add("PAYMENTS_URL", PAYMENTS::url);
        registry.add("LOANS_URL", LOANS::url);
        registry.add("CARDS_URL", CARDS::url);
    }

    @AfterAll
    static void stop() {
        USERS.close();
        ACCOUNTS.close();
        TRANSFERS.close();
        MOVEMENTS.close();
        PAYMENTS.close();
        LOANS.close();
        CARDS.close();
    }

    @BeforeEach
    void reset() {
        USERS.reset();
        ACCOUNTS.reset();
        TRANSFERS.reset();
        MOVEMENTS.reset();
        PAYMENTS.reset();
        LOANS.reset();
        CARDS.reset();
    }

    @LocalServerPort
    int port;

    HttpResponse<String> send(String method, String pathAndQuery, String... headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + pathAndQuery))
                .method(method, method.equals("POST")
                        ? HttpRequest.BodyPublishers.ofString("{\"accountNumber\":\"0000000001\"}")
                        : HttpRequest.BodyPublishers.noBody());
        if (method.equals("POST")) {
            b.header("Content-Type", "application/json");
        }
        for (int i = 0; i < headers.length; i += 2) {
            b.header(headers[i], headers[i + 1]);
        }
        return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    // AC-016-13
    @Test
    void cardsRoute_forwardsEveryEndpointWithTheUserIdFromTheToken() throws Exception {
        String bearer = "Bearer " + TestTokens.valid();
        String card = "3f2504e0-4f89-11d3-9a0c-0305e82c3301";
        List<String[]> calls = List.of(
                new String[]{"GET", "/api/cards/merchants"},
                new String[]{"POST", "/api/cards"},
                new String[]{"GET", "/api/cards"},
                new String[]{"GET", "/api/cards/" + card},
                new String[]{"POST", "/api/cards/" + card + "/purchases"},
                new String[]{"GET", "/api/cards/" + card + "/purchases?page=0&size=20"},
                new String[]{"GET", "/api/cards/" + card + "/statements?page=0&size=20"},
                new String[]{"GET", "/api/cards/" + card + "/statements/1"},
                new String[]{"POST", "/api/cards/" + card + "/payments"},
                new String[]{"GET", "/api/cards/" + card + "/payments/" + card},
                new String[]{"GET", "/api/cards/" + card + "/payments?page=0&size=20"});
        for (String[] call : calls) {
            CARDS.reset();

            HttpResponse<String> r = send(call[0], call[1], "Authorization", bearer);

            assertThat(r.statusCode()).as(call[1]).isEqualTo(201); // the fake backend's answer
            assertThat(CARDS.requests()).as(call[1]).hasSize(1);
            var got = CARDS.requests().getFirst();
            assertThat(got.method()).isEqualTo(call[0]);
            String expectedPath = call[1].contains("?") ? call[1].substring(0, call[1].indexOf('?')) : call[1];
            assertThat(got.path()).isEqualTo(expectedPath);
            if (call[1].contains("?")) {
                assertThat(got.query()).isEqualTo(call[1].substring(call[1].indexOf('?') + 1));
            }
            assertThat(got.header("X-User-Id")).containsExactly(TestTokens.USER);
            assertThat(got.header("X-Correlation-Id")).hasSize(1);
        }
        assertThat(USERS.requests()).isEmpty();
        assertThat(ACCOUNTS.requests()).isEmpty();
        assertThat(TRANSFERS.requests()).isEmpty();
        assertThat(MOVEMENTS.requests()).isEmpty();
        assertThat(PAYMENTS.requests()).isEmpty();
        assertThat(LOANS.requests()).isEmpty();
    }

    // AC-016-13
    @Test
    void cardsRoute_replacesAClientSentUserId() throws Exception {
        send("GET", "/api/cards", "Authorization", "Bearer " + TestTokens.valid(), "X-User-Id",
                "00000000-0000-0000-0000-000000000001");

        assertThat(CARDS.requests().getFirst().header("X-User-Id")).containsExactly(TestTokens.USER);
    }

    // AC-016-13
    @Test
    void cardsRoute_withoutOrWithInvalidToken_returns401AndBackendIsNotCalled() throws Exception {
        List<HttpResponse<String>> responses = List.of(
                send("GET", "/api/cards"),
                send("POST", "/api/cards"),
                send("GET", "/api/cards/merchants", "Authorization", "Bearer not-a-jwt"),
                send("GET", "/api/cards", "X-User-Id", TestTokens.USER));
        for (HttpResponse<String> r : responses) {
            assertThat(r.statusCode()).isEqualTo(401);
            assertThat(r.headers().firstValue("Content-Type").orElse("")).contains("application/problem+json");
            assertThat(r.body().replace(" ", "")).contains("\"errorCode\":\"UNAUTHORIZED\"");
        }
        assertThat(CARDS.requests()).isEmpty();
    }
}
