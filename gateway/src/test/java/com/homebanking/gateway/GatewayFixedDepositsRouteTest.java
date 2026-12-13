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

/** SPEC-010 AC-010-16: /api/fixed-deposits/** goes to fixed-deposits-service, protected like the others. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class GatewayFixedDepositsRouteTest {

    static final FakeBackend USERS = new FakeBackend();
    static final FakeBackend ACCOUNTS = new FakeBackend();
    static final FakeBackend TRANSFERS = new FakeBackend();
    static final FakeBackend MOVEMENTS = new FakeBackend();
    static final FakeBackend FIXED_DEPOSITS = new FakeBackend();

    @DynamicPropertySource
    static void backends(DynamicPropertyRegistry registry) {
        registry.add("USERS_URL", USERS::url);
        registry.add("ACCOUNTS_URL", ACCOUNTS::url);
        registry.add("TRANSFERS_URL", TRANSFERS::url);
        registry.add("MOVEMENTS_URL", MOVEMENTS::url);
        registry.add("FIXED_DEPOSITS_URL", FIXED_DEPOSITS::url);
    }

    @AfterAll
    static void stop() {
        USERS.close();
        ACCOUNTS.close();
        TRANSFERS.close();
        MOVEMENTS.close();
        FIXED_DEPOSITS.close();
    }

    @BeforeEach
    void reset() {
        USERS.reset();
        ACCOUNTS.reset();
        TRANSFERS.reset();
        MOVEMENTS.reset();
        FIXED_DEPOSITS.reset();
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

    // AC-010-16
    @Test
    void fixedDepositsRoute_forwardsEveryEndpointWithTheUserIdFromTheToken() throws Exception {
        String bearer = "Bearer " + TestTokens.valid();
        List<String[]> calls = List.of(
                new String[]{"GET", "/api/fixed-deposits/rates"},
                new String[]{"GET", "/api/fixed-deposits/quote?currency=ARS&amount=1000.00&termDays=30"},
                new String[]{"POST", "/api/fixed-deposits"},
                new String[]{"GET", "/api/fixed-deposits/3f2504e0-4f89-11d3-9a0c-0305e82c3301"},
                new String[]{"GET", "/api/fixed-deposits?page=0&size=20"});
        for (String[] call : calls) {
            FIXED_DEPOSITS.reset();

            HttpResponse<String> r = send(call[0], call[1], "Authorization", bearer);

            assertThat(r.statusCode()).as(call[1]).isEqualTo(201); // the fake backend's answer
            assertThat(FIXED_DEPOSITS.requests()).as(call[1]).hasSize(1);
            var got = FIXED_DEPOSITS.requests().getFirst();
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
    }

    // AC-010-16
    @Test
    void fixedDepositsRoute_replacesAClientSentUserId() throws Exception {
        send("GET", "/api/fixed-deposits", "Authorization", "Bearer " + TestTokens.valid(), "X-User-Id",
                "00000000-0000-0000-0000-000000000001");

        assertThat(FIXED_DEPOSITS.requests().getFirst().header("X-User-Id")).containsExactly(TestTokens.USER);
    }

    // AC-010-16
    @Test
    void fixedDepositsRoute_withoutOrWithInvalidToken_returns401AndBackendIsNotCalled() throws Exception {
        List<HttpResponse<String>> responses = List.of(
                send("GET", "/api/fixed-deposits"),
                send("GET", "/api/fixed-deposits/rates"),
                send("POST", "/api/fixed-deposits"),
                send("GET", "/api/fixed-deposits", "Authorization", "Bearer not-a-jwt"),
                send("GET", "/api/fixed-deposits", "X-User-Id", TestTokens.USER));
        for (HttpResponse<String> r : responses) {
            assertThat(r.statusCode()).isEqualTo(401);
            assertThat(r.headers().firstValue("Content-Type").orElse("")).contains("application/problem+json");
            assertThat(r.body().replace(" ", "")).contains("\"errorCode\":\"UNAUTHORIZED\"");
        }
        assertThat(FIXED_DEPOSITS.requests()).isEmpty();
    }
}
