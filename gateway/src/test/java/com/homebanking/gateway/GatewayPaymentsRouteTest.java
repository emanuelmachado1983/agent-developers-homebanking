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

/** SPEC-012 AC-012-14: /api/payments/** goes to payments-service, protected like the others. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class GatewayPaymentsRouteTest {

    static final FakeBackend USERS = new FakeBackend();
    static final FakeBackend ACCOUNTS = new FakeBackend();
    static final FakeBackend TRANSFERS = new FakeBackend();
    static final FakeBackend MOVEMENTS = new FakeBackend();
    static final FakeBackend PAYMENTS = new FakeBackend();

    @DynamicPropertySource
    static void backends(DynamicPropertyRegistry registry) {
        registry.add("USERS_URL", USERS::url);
        registry.add("ACCOUNTS_URL", ACCOUNTS::url);
        registry.add("TRANSFERS_URL", TRANSFERS::url);
        registry.add("MOVEMENTS_URL", MOVEMENTS::url);
        registry.add("PAYMENTS_URL", PAYMENTS::url);
    }

    @AfterAll
    static void stop() {
        USERS.close();
        ACCOUNTS.close();
        TRANSFERS.close();
        MOVEMENTS.close();
        PAYMENTS.close();
    }

    @BeforeEach
    void reset() {
        USERS.reset();
        ACCOUNTS.reset();
        TRANSFERS.reset();
        MOVEMENTS.reset();
        PAYMENTS.reset();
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

    // AC-012-14
    @Test
    void paymentsRoute_forwardsEveryEndpointWithTheUserIdFromTheToken() throws Exception {
        String bearer = "Bearer " + TestTokens.valid();
        List<String[]> calls = List.of(
                new String[]{"GET", "/api/payments/billers"},
                new String[]{"POST", "/api/payments"},
                new String[]{"GET", "/api/payments/3f2504e0-4f89-11d3-9a0c-0305e82c3301"},
                new String[]{"GET", "/api/payments?page=0&size=20"});
        for (String[] call : calls) {
            PAYMENTS.reset();

            HttpResponse<String> r = send(call[0], call[1], "Authorization", bearer);

            assertThat(r.statusCode()).as(call[1]).isEqualTo(201); // the fake backend's answer
            assertThat(PAYMENTS.requests()).as(call[1]).hasSize(1);
            var got = PAYMENTS.requests().getFirst();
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

    // AC-012-14
    @Test
    void paymentsRoute_replacesAClientSentUserId() throws Exception {
        send("GET", "/api/payments", "Authorization", "Bearer " + TestTokens.valid(), "X-User-Id",
                "00000000-0000-0000-0000-000000000001");

        assertThat(PAYMENTS.requests().getFirst().header("X-User-Id")).containsExactly(TestTokens.USER);
    }

    // AC-012-14
    @Test
    void paymentsRoute_withoutOrWithInvalidToken_returns401AndBackendIsNotCalled() throws Exception {
        List<HttpResponse<String>> responses = List.of(
                send("GET", "/api/payments"),
                send("POST", "/api/payments"),
                send("GET", "/api/payments", "Authorization", "Bearer not-a-jwt"),
                send("GET", "/api/payments", "X-User-Id", TestTokens.USER));
        for (HttpResponse<String> r : responses) {
            assertThat(r.statusCode()).isEqualTo(401);
            assertThat(r.headers().firstValue("Content-Type").orElse("")).contains("application/problem+json");
            assertThat(r.body().replace(" ", "")).contains("\"errorCode\":\"UNAUTHORIZED\"");
        }
        assertThat(PAYMENTS.requests()).isEmpty();
    }
}
