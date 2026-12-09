package com.homebanking.gateway;

import org.junit.jupiter.api.AfterAll;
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

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class GatewayTransfersRouteTest {

    static final FakeBackend USERS = new FakeBackend();
    static final FakeBackend ACCOUNTS = new FakeBackend();
    static final FakeBackend TRANSFERS = new FakeBackend();

    @DynamicPropertySource
    static void backends(DynamicPropertyRegistry registry) {
        registry.add("USERS_URL", USERS::url);
        registry.add("ACCOUNTS_URL", ACCOUNTS::url);
        registry.add("TRANSFERS_URL", TRANSFERS::url);
    }

    @AfterAll
    static void stop() {
        USERS.close();
        ACCOUNTS.close();
        TRANSFERS.close();
    }

    @LocalServerPort
    int port;

    // AC-002-01
    @Test
    void transfersRoute_forwardsMethodPathQueryAndBodyToTransfersBackend() throws Exception {
        String body = "{\"amount\":\"10.00\"}";
        HttpResponse<String> r = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/transfers/t1/steps?k=v&k=w"))
                        .header("Authorization", "Bearer " + TestTokens.valid())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(r.statusCode()).isEqualTo(201);
        assertThat(TRANSFERS.requests()).hasSize(1);
        var got = TRANSFERS.requests().getFirst();
        assertThat(got.method()).isEqualTo("POST");
        assertThat(got.path()).isEqualTo("/api/transfers/t1/steps");
        assertThat(got.query()).isEqualTo("k=v&k=w");
        assertThat(got.body()).isEqualTo(body);
        assertThat(got.header("X-User-Id")).containsExactly(TestTokens.USER);
        assertThat(USERS.requests()).isEmpty();
        assertThat(ACCOUNTS.requests()).isEmpty();
    }
}
