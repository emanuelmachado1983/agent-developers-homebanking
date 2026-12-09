package com.homebanking.gateway;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class GatewayTimeoutTest {

    static final AtomicInteger HITS = new AtomicInteger();
    /** Accepts the connection and the request, never answers. */
    static final DisposableServer HANGING = HttpServer.create().host("127.0.0.1").port(0)
            .handle((req, res) -> {
                HITS.incrementAndGet();
                return Mono.never();
            }).bindNow();

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("ACCOUNTS_URL", () -> "http://127.0.0.1:" + HANGING.port());
        registry.add("GATEWAY_RESPONSE_TIMEOUT", () -> "1s");
    }

    @AfterAll
    static void stop() {
        HANGING.disposeNow();
    }

    @LocalServerPort
    int port;

    // AC-002-08, D-002-06, D-002-05
    @Test
    void backendThatNeverAnswers_returns503ServiceUnavailableWithinTimeout() throws Exception {
        String id = UUID.randomUUID().toString();
        var req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/accounts/abc"))
                .header("Authorization", "Bearer " + TestTokens.valid())
                .header("X-Correlation-Id", id).GET().build();

        long start = System.nanoTime();
        HttpResponse<String> r = HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.ofString());
        Duration took = Duration.ofNanos(System.nanoTime() - start);

        assertThat(HITS.get()).isGreaterThanOrEqualTo(1);
        assertThat(r.statusCode()).isEqualTo(503);
        assertThat(r.headers().firstValue("Content-Type").orElse("")).contains("application/problem+json");
        assertThat(r.body().replace(" ", "")).contains("\"errorCode\":\"SERVICE_UNAVAILABLE\"").contains("\"status\":503");
        assertThat(r.body()).doesNotContain("Exception").doesNotContain("Timeout").doesNotContain("at io.")
                .doesNotContain("at com.").doesNotContain("127.0.0.1").doesNotContain("stackTrace");
        assertThat(r.headers().allValues("X-Correlation-Id")).containsExactly(id);
        assertThat(took).isGreaterThanOrEqualTo(Duration.ofMillis(800)).isLessThan(Duration.ofSeconds(8));
    }
}
