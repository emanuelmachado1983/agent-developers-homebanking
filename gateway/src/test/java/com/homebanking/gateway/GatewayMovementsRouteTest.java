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

/** SPEC-006 gateway route: /api/movements/** goes to movements-service, protected like the others. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class GatewayMovementsRouteTest {

    static final FakeBackend USERS = new FakeBackend();
    static final FakeBackend ACCOUNTS = new FakeBackend();
    static final FakeBackend TRANSFERS = new FakeBackend();
    static final FakeBackend MOVEMENTS = new FakeBackend();

    @DynamicPropertySource
    static void backends(DynamicPropertyRegistry registry) {
        registry.add("USERS_URL", USERS::url);
        registry.add("ACCOUNTS_URL", ACCOUNTS::url);
        registry.add("TRANSFERS_URL", TRANSFERS::url);
        registry.add("MOVEMENTS_URL", MOVEMENTS::url);
    }

    @AfterAll
    static void stop() {
        USERS.close();
        ACCOUNTS.close();
        TRANSFERS.close();
        MOVEMENTS.close();
    }

    @BeforeEach
    void reset() {
        MOVEMENTS.reset();
        ACCOUNTS.reset();
        TRANSFERS.reset();
        USERS.reset();
    }

    @LocalServerPort
    int port;

    HttpResponse<String> get(String pathAndQuery, String... headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + pathAndQuery)).GET();
        for (int i = 0; i < headers.length; i += 2) {
            b.header(headers[i], headers[i + 1]);
        }
        return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    // AC-006-15
    @Test
    void movementsRoute_forwardsToMovementsBackendWithUserIdFromTheToken() throws Exception {
        String query = "accountNumber=0000000001&from=2026-12-12T03:00:00Z&entryType=DEPOSIT&entryType=WITHDRAWAL";
        HttpResponse<String> r = get("/api/movements?" + query, "Authorization", "Bearer " + TestTokens.valid());

        assertThat(r.statusCode()).isEqualTo(201);   // the fake backend's answer
        assertThat(MOVEMENTS.requests()).hasSize(1);
        var got = MOVEMENTS.requests().getFirst();
        assertThat(got.method()).isEqualTo("GET");
        assertThat(got.path()).isEqualTo("/api/movements");
        assertThat(got.query()).isEqualTo(query);
        assertThat(got.header("X-User-Id")).containsExactly(TestTokens.USER);
        assertThat(got.header("X-Correlation-Id")).hasSize(1);
        assertThat(got.header("X-Correlation-Id").getFirst()).isNotBlank();
        assertThat(USERS.requests()).isEmpty();
        assertThat(ACCOUNTS.requests()).isEmpty();
        assertThat(TRANSFERS.requests()).isEmpty();
    }

    // AC-006-15
    @Test
    void movementsSummaryRoute_isForwardedToo() throws Exception {
        HttpResponse<String> r = get("/api/movements/summary", "Authorization", "Bearer " + TestTokens.valid());

        assertThat(r.statusCode()).isEqualTo(201);
        assertThat(MOVEMENTS.requests()).hasSize(1);
        assertThat(MOVEMENTS.requests().getFirst().path()).isEqualTo("/api/movements/summary");
    }

    // AC-006-15
    @Test
    void movementsRoute_replacesAClientSentUserId() throws Exception {
        get("/api/movements", "Authorization", "Bearer " + TestTokens.valid(), "X-User-Id",
                "00000000-0000-0000-0000-000000000001");

        assertThat(MOVEMENTS.requests().getFirst().header("X-User-Id")).containsExactly(TestTokens.USER);
    }

    // AC-006-15
    @Test
    void movementsRoute_withoutOrWithInvalidToken_returns401AndBackendIsNotCalled() throws Exception {
        List<HttpResponse<String>> responses = List.of(
                get("/api/movements"),
                get("/api/movements/summary"),
                get("/api/movements", "Authorization", "Bearer not-a-jwt"),
                get("/api/movements", "X-User-Id", TestTokens.USER));
        for (HttpResponse<String> r : responses) {
            assertThat(r.statusCode()).isEqualTo(401);
            assertThat(r.headers().firstValue("Content-Type").orElse("")).contains("application/problem+json");
            assertThat(r.body().replace(" ", "")).contains("\"errorCode\":\"UNAUTHORIZED\"");
        }
        assertThat(MOVEMENTS.requests()).isEmpty();
    }
}
