package com.homebanking.gateway;

import com.nimbusds.jose.JWSAlgorithm;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class GatewayRoutingSecurityTest {

    static final FakeBackend USERS = new FakeBackend();
    static final FakeBackend ACCOUNTS = new FakeBackend();
    static final String TRANSFERS_DOWN = FakeBackend.closedPortUrl();
    static final String ORIGIN = "http://localhost:4200";
    static final java.util.regex.Pattern UUID_RE =
            java.util.regex.Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");

    @DynamicPropertySource
    static void backends(DynamicPropertyRegistry registry) {
        registry.add("USERS_URL", USERS::url);
        registry.add("ACCOUNTS_URL", ACCOUNTS::url);
        registry.add("TRANSFERS_URL", () -> TRANSFERS_DOWN);
    }

    @AfterAll
    static void stop() {
        USERS.close();
        ACCOUNTS.close();
    }

    @LocalServerPort
    int port;

    final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void reset() {
        USERS.reset();
        ACCOUNTS.reset();
    }

    HttpResponse<String> send(String method, String pathAndQuery, String body, String... headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + pathAndQuery))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        for (int i = 0; i < headers.length; i += 2) {
            b.header(headers[i], headers[i + 1]);
        }
        return client.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    String bearer(String token) {
        return "Bearer " + token;
    }

    void assertUnauthorizedAndBackendUntouched(HttpResponse<String> r) {
        assertThat(r.statusCode()).isEqualTo(401);
        assertThat(r.headers().firstValue("Content-Type").orElse("")).contains("application/problem+json");
        assertThat(r.body().replace(" ", "")).contains("\"errorCode\":\"UNAUTHORIZED\"");
        assertThat(USERS.requests()).isEmpty();
        assertThat(ACCOUNTS.requests()).isEmpty();
    }

    // ---------- AC-002-01 ----------

    // AC-002-01
    @Test
    void usersRoute_forwardsMethodPathQueryAndBodyUnchanged() throws Exception {
        String body = "{\"name\":\"x\",\"n\":1}";
        var r = send("PUT", "/api/users/me/profile?a=1&b=two%20words", body,
                "Authorization", bearer(TestTokens.valid()), "Content-Type", "application/json");

        assertThat(r.statusCode()).isEqualTo(201);
        assertThat(USERS.requests()).hasSize(1);
        var got = USERS.requests().getFirst();
        assertThat(got.method()).isEqualTo("PUT");
        assertThat(got.path()).isEqualTo("/api/users/me/profile");
        assertThat(got.query()).isEqualTo("a=1&b=two%20words");
        assertThat(got.body()).isEqualTo(body);
        assertThat(ACCOUNTS.requests()).isEmpty();
    }

    // AC-002-01
    @Test
    void authRoute_goesToUsersBackend() throws Exception {
        String body = "{\"email\":\"a@b.c\",\"password\":\"pw\"}";
        send("POST", "/api/auth/login?x=y", body, "Content-Type", "application/json");

        assertThat(USERS.requests()).hasSize(1);
        var got = USERS.requests().getFirst();
        assertThat(got.method()).isEqualTo("POST");
        assertThat(got.path()).isEqualTo("/api/auth/login");
        assertThat(got.query()).isEqualTo("x=y");
        assertThat(got.body()).isEqualTo(body);
        assertThat(ACCOUNTS.requests()).isEmpty();
    }

    // AC-002-01
    @Test
    void accountsRoute_forwardsGetWithQueryToAccountsBackend() throws Exception {
        send("GET", "/api/accounts/abc/movements?page=2&size=10", null, "Authorization", bearer(TestTokens.valid()));

        assertThat(ACCOUNTS.requests()).hasSize(1);
        var got = ACCOUNTS.requests().getFirst();
        assertThat(got.method()).isEqualTo("GET");
        assertThat(got.path()).isEqualTo("/api/accounts/abc/movements");
        assertThat(got.query()).isEqualTo("page=2&size=10");
        assertThat(USERS.requests()).isEmpty();
    }

    // AC-002-01
    @Test
    void accountsRoute_forwardsDeleteAndPostBody() throws Exception {
        String body = "{\"amount\":\"10.00\"}";
        send("POST", "/api/accounts", body, "Authorization", bearer(TestTokens.valid()), "Content-Type", "application/json");
        send("DELETE", "/api/accounts/xyz", null, "Authorization", bearer(TestTokens.valid()));

        assertThat(ACCOUNTS.requests()).extracting(FakeBackend.Received::method).containsExactly("POST", "DELETE");
        assertThat(ACCOUNTS.requests().getFirst().body()).isEqualTo(body);
        assertThat(ACCOUNTS.requests().get(1).path()).isEqualTo("/api/accounts/xyz");
    }

    // AC-002-01 (transfers route points at a closed port in this test class; its target is checked in
    // GatewayTransfersRouteTest with its own fake backend)

    // ---------- AC-002-02 ----------

    // AC-002-02
    @Test
    void protectedRoute_withoutToken_returns401() throws Exception {
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null));
    }

    // AC-002-02
    @Test
    void protectedUsersRoute_withoutToken_returns401() throws Exception {
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/users/me", null));
    }

    // AC-002-02
    @Test
    void protectedRoute_withMalformedAuthorizationHeader_returns401() throws Exception {
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null, "Authorization", "Bearer not-a-jwt"));
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null, "Authorization", "Basic abc"));
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null, "Authorization", "Bearer "));
    }

    // AC-002-02
    @Test
    void protectedRoute_withInvalidSignature_returns401() throws Exception {
        String t = TestTokens.build(JWSAlgorithm.HS256, TestTokens.OTHER_SECRET,
                TestTokens.ISSUER, TestTokens.USER, Instant.now().plusSeconds(300));
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null, "Authorization", bearer(t)));
    }

    // AC-002-02
    @Test
    void protectedRoute_withTamperedPayload_returns401() throws Exception {
        String[] parts = TestTokens.valid().split("\\.");
        String otherSub = TestTokens.validFor(UUID.randomUUID().toString()).split("\\.")[1];
        String t = parts[0] + "." + otherSub + "." + parts[2];
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null, "Authorization", bearer(t)));
    }

    // AC-002-02, D-002-03
    @Test
    void protectedRoute_withTokenExpiredLongAgo_returns401() throws Exception {
        String t = TestTokens.build(JWSAlgorithm.HS256, TestTokens.SECRET, TestTokens.ISSUER, TestTokens.USER,
                Instant.now().minusSeconds(3600));
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null, "Authorization", bearer(t)));
    }

    // AC-002-02, D-002-03 (no leeway)
    @Test
    void protectedRoute_withTokenExpiredOneSecondAgo_returns401() throws Exception {
        String t = TestTokens.build(JWSAlgorithm.HS256, TestTokens.SECRET, TestTokens.ISSUER, TestTokens.USER,
                Instant.now().minusSeconds(1));
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null, "Authorization", bearer(t)));
    }

    // AC-002-02, D-002-03 (no leeway)
    @Test
    void protectedRoute_withTokenExpiredTwoSecondsAgo_returns401() throws Exception {
        String t = TestTokens.build(JWSAlgorithm.HS256, TestTokens.SECRET, TestTokens.ISSUER, TestTokens.USER,
                Instant.now().minusSeconds(2));
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null, "Authorization", bearer(t)));
    }

    // AC-002-02
    @Test
    void protectedRoute_withWrongIssuer_returns401() throws Exception {
        String t = TestTokens.build(JWSAlgorithm.HS256, TestTokens.SECRET, "someone-else", TestTokens.USER,
                Instant.now().plusSeconds(300));
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null, "Authorization", bearer(t)));
    }

    // AC-002-02, D-002-04
    @Test
    void protectedRoute_withTokenWithoutExp_returns401() throws Exception {
        assertUnauthorizedAndBackendUntouched(
                send("GET", "/api/accounts", null, "Authorization", bearer(TestTokens.withoutExp())));
        assertUnauthorizedAndBackendUntouched(
                send("GET", "/api/users/me", null, "Authorization", bearer(TestTokens.withoutExp())));
    }

    // AC-002-02
    @Test
    void protectedRoute_withMissingIssuer_returns401() throws Exception {
        String t = TestTokens.build(JWSAlgorithm.HS256, TestTokens.SECRET, null, TestTokens.USER,
                Instant.now().plusSeconds(300));
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null, "Authorization", bearer(t)));
    }

    // AC-002-02, D-002-01
    @Test
    void protectedRoute_withAlgNone_returns401() throws Exception {
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null, "Authorization", bearer(TestTokens.algNone())));
    }

    // AC-002-02, D-002-01
    @Test
    void protectedRoute_withNonHs256Algorithms_returns401() throws Exception {
        for (JWSAlgorithm alg : List.of(JWSAlgorithm.HS384, JWSAlgorithm.HS512)) {
            String t = TestTokens.build(alg, TestTokens.SECRET + TestTokens.SECRET, TestTokens.ISSUER, TestTokens.USER,
                    Instant.now().plusSeconds(300));
            assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null, "Authorization", bearer(t)));
        }
    }

    // AC-002-02, D-002-03
    @Test
    void protectedRoute_withMissingSub_returns401() throws Exception {
        String t = TestTokens.build(JWSAlgorithm.HS256, TestTokens.SECRET, TestTokens.ISSUER, null,
                Instant.now().plusSeconds(300));
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null, "Authorization", bearer(t)));
    }

    // AC-002-02, D-002-03
    @Test
    void protectedRoute_withNonUuidSub_returns401() throws Exception {
        for (String sub : List.of("not-a-uuid", "12345", "admin", "' OR 1=1 --")) {
            assertUnauthorizedAndBackendUntouched(
                    send("GET", "/api/accounts", null, "Authorization", bearer(TestTokens.validFor(sub))));
        }
    }

    // AC-002-02, D-002-03
    @Test
    void protectedRoute_withBlankSub_returns401() throws Exception {
        for (String sub : List.of("", " ", "   ")) {
            assertUnauthorizedAndBackendUntouched(
                    send("GET", "/api/accounts", null, "Authorization", bearer(TestTokens.validFor(sub))));
        }
    }

    // AC-002-02
    @Test
    void protectedRoute_withGarbageTokenStrings_returns401() throws Exception {
        for (String garbage : List.of("garbage", "a.b.c", "a.b", "....", "eyJhbGciOiJIUzI1NiJ9.e30.", "%%%.%%%.%%%",
                "x".repeat(5000))) {
            assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null, "Authorization", bearer(garbage)));
        }
    }

    // AC-002-02
    @Test
    void protectedRoute_withValidJwtButNonBearerScheme_returns401() throws Exception {
        String t = TestTokens.valid();
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null, "Authorization", "Token " + t));
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null, "Authorization", "Basic " + t));
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/accounts", null, "Authorization", t));
    }

    // AC-002-07, AC-002-06
    @Test
    void corsActualRequest_withValidToken_getsCorrelationIdAndExposedHeaders() throws Exception {
        String id = UUID.randomUUID().toString();
        var r = send("POST", "/api/accounts", "{}", "Origin", ORIGIN, "Authorization", bearer(TestTokens.valid()),
                "Content-Type", "application/json", "X-Correlation-Id", id);

        assertThat(r.statusCode()).isEqualTo(201);
        assertThat(r.headers().firstValue("Access-Control-Allow-Origin")).hasValue(ORIGIN);
        assertThat(r.headers().firstValue("Access-Control-Expose-Headers").orElse("").toLowerCase())
                .contains("location", "x-correlation-id");
        assertThat(r.headers().allValues("X-Correlation-Id")).containsExactly(id);
        assertThat(r.headers().firstValue("Location")).isPresent();
        assertThat(ACCOUNTS.requests().getFirst().header("X-Correlation-Id")).containsExactly(id);
        assertThat(ACCOUNTS.requests().getFirst().header("X-User-Id")).containsExactly(TestTokens.USER);
    }

    // AC-002-07
    @Test
    void corsActualRequest_fromFrontendOrigin_withoutToken_is401WithCorsHeaders() throws Exception {
        var r = send("GET", "/api/accounts", null, "Origin", ORIGIN);
        assertThat(r.statusCode()).isEqualTo(401);
        assertThat(r.headers().firstValue("Access-Control-Allow-Origin")).hasValue(ORIGIN);
    }

    // AC-002-02
    @Test
    void unauthorizedResponse_doesNotLeakTokenOrSecretOrStackTrace(CapturedOutput output) throws Exception {
        String t = TestTokens.build(JWSAlgorithm.HS256, TestTokens.SECRET, "someone-else", TestTokens.USER,
                Instant.now().plusSeconds(300));
        var r = send("GET", "/api/accounts", null, "Authorization", bearer(t));
        assertThat(r.body()).doesNotContain(t).doesNotContain(TestTokens.SECRET).doesNotContain("Exception")
                .doesNotContain("at com.").doesNotContain("someone-else");
        assertThat(output.getAll()).doesNotContain(TestTokens.SECRET);
    }

    // ---------- AC-002-03 ----------

    // AC-002-03
    @Test
    void validToken_backendReceivesUserIdFromSub() throws Exception {
        var r = send("GET", "/api/accounts", null, "Authorization", bearer(TestTokens.valid()));

        assertThat(r.statusCode()).isEqualTo(201);
        assertThat(ACCOUNTS.requests()).hasSize(1);
        assertThat(ACCOUNTS.requests().getFirst().header("X-User-Id")).containsExactly(TestTokens.USER);
    }

    // AC-002-03
    @Test
    void validToken_onUsersRoute_backendReceivesUserIdFromSub() throws Exception {
        String sub = UUID.randomUUID().toString();
        send("GET", "/api/users/me", null, "Authorization", bearer(TestTokens.validFor(sub)));
        assertThat(USERS.requests().getFirst().header("X-User-Id")).containsExactly(sub);
    }

    // ---------- AC-002-04 ----------

    // AC-002-04
    @Test
    void clientUserId_onPublicRoute_neverReachesBackend() throws Exception {
        send("POST", "/api/auth/login", "{}", "X-User-Id", UUID.randomUUID().toString(), "Content-Type", "application/json");
        send("POST", "/api/auth/register", "{}", "x-user-id", "attacker", "Content-Type", "application/json");

        assertThat(USERS.requests()).hasSize(2);
        USERS.requests().forEach(rq -> assertThat(rq.header("X-User-Id")).isEmpty());
    }

    // AC-002-04
    @Test
    void clientUserId_onProtectedRoute_withValidToken_isReplacedBySub() throws Exception {
        String forged = UUID.randomUUID().toString();
        send("GET", "/api/accounts", null, "Authorization", bearer(TestTokens.valid()),
                "X-User-Id", forged, "x-user-id", UUID.randomUUID().toString());

        assertThat(ACCOUNTS.requests().getFirst().header("X-User-Id")).containsExactly(TestTokens.USER);
    }

    // AC-002-04
    @Test
    void clientUserId_onProtectedRoute_withoutToken_returns401AndNothingForwarded() throws Exception {
        assertUnauthorizedAndBackendUntouched(
                send("GET", "/api/accounts", null, "X-User-Id", UUID.randomUUID().toString()));
    }

    // ---------- AC-002-05 ----------

    // AC-002-05
    @Test
    void register_withoutToken_isForwarded() throws Exception {
        var r = send("POST", "/api/auth/register", "{\"email\":\"a@b.c\"}", "Content-Type", "application/json");
        assertThat(r.statusCode()).isEqualTo(201);
        assertThat(USERS.requests()).hasSize(1);
        assertThat(USERS.requests().getFirst().path()).isEqualTo("/api/auth/register");
    }

    // AC-002-05
    @Test
    void login_withoutToken_isForwarded() throws Exception {
        var r = send("POST", "/api/auth/login", "{\"email\":\"a@b.c\"}", "Content-Type", "application/json");
        assertThat(r.statusCode()).isEqualTo(201);
        assertThat(USERS.requests()).hasSize(1);
        assertThat(USERS.requests().getFirst().path()).isEqualTo("/api/auth/login");
    }

    // AC-002-05
    @Test
    void login_withInvalidTokenSent_isStillForwarded() throws Exception {
        var r = send("POST", "/api/auth/login", "{}", "Authorization", "Bearer garbage", "Content-Type", "application/json");
        assertThat(r.statusCode()).isEqualTo(201);
        assertThat(USERS.requests()).hasSize(1);
    }

    // AC-002-05
    @Test
    void actuatorHealth_isPublic() throws Exception {
        var r = send("GET", "/actuator/health", null);
        assertThat(r.statusCode()).isEqualTo(200);
    }

    // AC-002-05 (only these two auth paths are public)
    @Test
    void otherAuthPaths_areNotPublic() throws Exception {
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/auth/login", null));
        assertUnauthorizedAndBackendUntouched(send("POST", "/api/auth/other", "{}"));
    }

    // ---------- AC-002-06 ----------

    // AC-002-06
    @Test
    void correlationId_missing_isGeneratedAndReachesBackendAndResponse() throws Exception {
        var r = send("GET", "/api/accounts", null, "Authorization", bearer(TestTokens.valid()));

        String toBackend = ACCOUNTS.requests().getFirst().header("X-Correlation-Id").getFirst();
        assertThat(UUID_RE.matcher(toBackend)).matches();
        assertThat(r.headers().allValues("X-Correlation-Id")).containsExactly(toBackend);
    }

    // AC-002-06
    @Test
    void correlationId_validUuid_isPreserved() throws Exception {
        String id = UUID.randomUUID().toString();
        var r = send("GET", "/api/accounts", null, "Authorization", bearer(TestTokens.valid()), "X-Correlation-Id", id);

        assertThat(ACCOUNTS.requests().getFirst().header("X-Correlation-Id")).containsExactly(id);
        assertThat(r.headers().allValues("X-Correlation-Id")).containsExactly(id);
    }

    // AC-002-06
    @Test
    void correlationId_notAUuid_isReplacedByGeneratedUuid() throws Exception {
        for (String bad : List.of("not-a-uuid", "12345", "<script>", "a".repeat(200))) {
            ACCOUNTS.reset();
            var r = send("GET", "/api/accounts", null, "Authorization", bearer(TestTokens.valid()), "X-Correlation-Id", bad);
            String toBackend = ACCOUNTS.requests().getFirst().header("X-Correlation-Id").getFirst();
            assertThat(toBackend).isNotEqualTo(bad);
            assertThat(UUID_RE.matcher(toBackend)).matches();
            assertThat(r.headers().allValues("X-Correlation-Id")).containsExactly(toBackend);
        }
    }

    // AC-002-06
    @Test
    void correlationId_onPublicRoute_isForwarded() throws Exception {
        String id = UUID.randomUUID().toString();
        var r = send("POST", "/api/auth/login", "{}", "X-Correlation-Id", id);
        assertThat(USERS.requests().getFirst().header("X-Correlation-Id")).containsExactly(id);
        assertThat(r.headers().allValues("X-Correlation-Id")).containsExactly(id);
    }

    // AC-002-06
    @Test
    void correlationId_isPresentOn401() throws Exception {
        var generated = send("GET", "/api/accounts", null);
        assertThat(generated.statusCode()).isEqualTo(401);
        assertThat(UUID_RE.matcher(generated.headers().firstValue("X-Correlation-Id").orElse(""))).matches();

        String id = UUID.randomUUID().toString();
        var kept = send("GET", "/api/accounts", null, "X-Correlation-Id", id);
        assertThat(kept.headers().allValues("X-Correlation-Id")).containsExactly(id);
    }

    // AC-002-06
    @Test
    void correlationId_isPresentOn503() throws Exception {
        String id = UUID.randomUUID().toString();
        var r = send("GET", "/api/transfers", null, "Authorization", bearer(TestTokens.valid()), "X-Correlation-Id", id);
        assertThat(r.statusCode()).isEqualTo(503);
        assertThat(r.headers().allValues("X-Correlation-Id")).containsExactly(id);

        var r2 = send("GET", "/api/transfers", null, "Authorization", bearer(TestTokens.valid()));
        assertThat(UUID_RE.matcher(r2.headers().firstValue("X-Correlation-Id").orElse(""))).matches();
    }

    // ---------- AC-002-07 ----------

    // AC-002-07
    @Test
    void corsPreflight_fromFrontendOrigin_succeeds() throws Exception {
        var r = send("OPTIONS", "/api/accounts", null, "Origin", ORIGIN,
                "Access-Control-Request-Method", "POST",
                "Access-Control-Request-Headers", "authorization,content-type,x-correlation-id");

        assertThat(r.statusCode()).isIn(200, 204);
        assertThat(r.headers().firstValue("Access-Control-Allow-Origin")).hasValue(ORIGIN);
        String methods = r.headers().firstValue("Access-Control-Allow-Methods").orElse("").toUpperCase();
        assertThat(methods).contains("GET", "POST", "PUT", "DELETE", "OPTIONS");
        String headers = r.headers().firstValue("Access-Control-Allow-Headers").orElse("").toLowerCase();
        assertThat(headers).contains("authorization", "content-type", "x-correlation-id");
        assertThat(ACCOUNTS.requests()).isEmpty();
        assertThat(USERS.requests()).isEmpty();
    }

    // AC-002-07
    @Test
    void corsPreflight_onPublicRoute_fromFrontendOrigin_succeedsWithoutToken() throws Exception {
        var r = send("OPTIONS", "/api/auth/login", null, "Origin", ORIGIN,
                "Access-Control-Request-Method", "POST", "Access-Control-Request-Headers", "content-type");
        assertThat(r.statusCode()).isIn(200, 204);
        assertThat(r.headers().firstValue("Access-Control-Allow-Origin")).hasValue(ORIGIN);
    }

    // AC-002-07
    @Test
    void corsPreflight_fromOtherOrigin_isRejected() throws Exception {
        var r = send("OPTIONS", "/api/accounts", null, "Origin", "http://evil.example.com",
                "Access-Control-Request-Method", "POST", "Access-Control-Request-Headers", "authorization");

        assertThat(r.statusCode()).isEqualTo(403);
        assertThat(r.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
        assertThat(ACCOUNTS.requests()).isEmpty();
    }

    // AC-002-07
    @Test
    void corsPreflight_withDisallowedHeader_isRejected() throws Exception {
        var r = send("OPTIONS", "/api/accounts", null, "Origin", ORIGIN,
                "Access-Control-Request-Method", "POST", "Access-Control-Request-Headers", "x-user-id");
        assertThat(r.statusCode()).isEqualTo(403);
    }

    // AC-002-07
    @Test
    void corsActualRequest_fromFrontendOrigin_exposesLocationAndCorrelationId() throws Exception {
        var r = send("GET", "/api/accounts", null, "Origin", ORIGIN, "Authorization", bearer(TestTokens.valid()));

        assertThat(r.headers().firstValue("Access-Control-Allow-Origin")).hasValue(ORIGIN);
        String exposed = r.headers().firstValue("Access-Control-Expose-Headers").orElse("").toLowerCase();
        assertThat(exposed).contains("location", "x-correlation-id");
    }

    // AC-002-07
    @Test
    void corsActualRequest_fromOtherOrigin_getsNoAllowOriginHeader() throws Exception {
        var r = send("GET", "/api/accounts", null, "Origin", "http://evil.example.com",
                "Authorization", bearer(TestTokens.valid()));
        assertThat(r.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
    }

    // ---------- AC-002-08 ----------

    // AC-002-08
    @Test
    void backendDown_returns503ServiceUnavailableWithoutStackTrace() throws Exception {
        var r = send("GET", "/api/transfers/abc", null, "Authorization", bearer(TestTokens.valid()));

        assertThat(r.statusCode()).isEqualTo(503);
        assertThat(r.headers().firstValue("Content-Type").orElse("")).contains("application/problem+json");
        String body = r.body();
        assertThat(body.replace(" ", "")).contains("\"errorCode\":\"SERVICE_UNAVAILABLE\"").contains("\"status\":503");
        assertThat(body).doesNotContain("Exception").doesNotContain("Connection refused").doesNotContain("at com.")
                .doesNotContain("at io.").doesNotContain("127.0.0.1").doesNotContain("stackTrace");
    }

    // ---------- D-002-07 ----------

    // D-002-07, D-002-05
    @Test
    void unroutedPath_withValidToken_returns404NotFoundWithCorrelationId() throws Exception {
        for (String path : List.of("/api/unknown", "/foo", "/api", "/api/accountsx")) {
            String id = UUID.randomUUID().toString();
            var r = send("GET", path, null, "Authorization", bearer(TestTokens.valid()), "X-Correlation-Id", id);
            assertThat(r.statusCode()).as(path).isEqualTo(404);
            assertThat(r.headers().firstValue("Content-Type").orElse("")).contains("application/problem+json");
            assertThat(r.body().replace(" ", "")).contains("\"errorCode\":\"NOT_FOUND\"").contains("\"status\":404");
            assertThat(r.body()).doesNotContain("Exception").doesNotContain("at com.").doesNotContain("at org.");
            assertThat(r.headers().allValues("X-Correlation-Id")).containsExactly(id);
        }
        assertThat(USERS.requests()).isEmpty();
        assertThat(ACCOUNTS.requests()).isEmpty();
        var gen = send("GET", "/api/unknown", null, "Authorization", bearer(TestTokens.valid()));
        assertThat(UUID_RE.matcher(gen.headers().firstValue("X-Correlation-Id").orElse(""))).matches();
    }

    // D-002-07
    @Test
    void unroutedPath_withoutToken_returns401NotNotFound() throws Exception {
        for (String path : List.of("/api/unknown", "/foo", "/api")) {
            assertUnauthorizedAndBackendUntouched(send("GET", path, null));
        }
        assertUnauthorizedAndBackendUntouched(send("GET", "/api/unknown", null, "Authorization", "Bearer garbage"));
    }

    // ---------- Public route bypass attempts (regression) ----------

    String raw(String requestLine) throws Exception {
        try (var socket = new java.net.Socket("127.0.0.1", port)) {
            socket.setSoTimeout(10_000);
            String req = requestLine + " HTTP/1.1\r\nHost: localhost:" + port
                    + "\r\nContent-Type: application/json\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}";
            socket.getOutputStream().write(req.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            return new String(socket.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    // AC-002-02, AC-002-05
    @Test
    void publicRouteBypassAttempts_areRejectedWith401AndBackendNeverCalled() throws Exception {
        for (String line : List.of(
                "POST /api/auth/login/",
                "POST //api/auth/login",
                "POST /api/auth/login;x=1",
                "POST /api/auth/log%69n",
                "POST /api/auth/login/../../accounts",
                "POST /api/auth/login/%2e%2e/%2e%2e/accounts",
                "POST /API/auth/login",
                "POST /api/auth/register/",
                "POST /api/auth/%72egister",
                "GET /api/auth/login",
                "GET /api/auth/register",
                "PUT /api/auth/login",
                "GET /actuator/health/../env",
                "GET /actuator/env")) {
            String resp = raw(line);
            assertThat(resp).as(line).startsWith("HTTP/1.1 401");
            assertThat(resp.replace(" ", "")).as(line).contains("\"errorCode\":\"UNAUTHORIZED\"");
            assertThat(USERS.requests()).as(line).isEmpty();
            assertThat(ACCOUNTS.requests()).as(line).isEmpty();
        }
    }

    // AC-002-05 sanity: the raw client really reaches the public route
    @Test
    void rawClient_onExactPublicPath_isForwarded() throws Exception {
        String resp = raw("POST /api/auth/login");
        assertThat(resp).startsWith("HTTP/1.1 201");
        assertThat(USERS.requests()).hasSize(1);
    }

    // ---------- Secret in logs ----------

    @Test
    void secret_neverAppearsInOutput(CapturedOutput output) throws Exception {
        send("GET", "/api/accounts", null, "Authorization", bearer(TestTokens.valid()));
        send("GET", "/api/transfers", null, "Authorization", bearer(TestTokens.valid()));
        assertThat(output.getAll()).doesNotContain(TestTokens.SECRET);
    }
}
