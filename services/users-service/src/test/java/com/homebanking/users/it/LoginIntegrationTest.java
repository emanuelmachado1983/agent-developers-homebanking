package com.homebanking.users.it;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.web.servlet.MvcResult;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** SPEC-001 POST /api/auth/login and JWT. */
class LoginIntegrationTest extends UsersIntegrationTestSupport {

    static NimbusJwtDecoder decoder(String secret) {
        return NimbusJwtDecoder
                .withSecretKey(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"))
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
    }

    static String decodedPart(String token, int index) {
        return new String(Base64.getUrlDecoder().decode(token.split("\\.")[index]), StandardCharsets.UTF_8);
    }

    // AC-001-07
    @Test
    void login_withValidCredentials_returns200WithBearerTokenExpiringIn900Seconds() throws Exception {
        String email = uniqueEmail();
        registerOk(email);

        MvcResult result = login(email, VALID_PASSWORD);

        assertThat(result.getResponse().getStatus()).as(content(result)).isEqualTo(200);
        Map<String, Object> response = json(result);
        assertThat(response).containsOnlyKeys("accessToken", "tokenType", "expiresIn");
        assertThat(response).containsEntry("tokenType", "Bearer").containsEntry("expiresIn", 900);
        assertThat((String) response.get("accessToken")).isNotBlank();
    }

    // AC-001-07
    @Test
    void login_token_isHs256SignedWithJwtSecret_subIsUserId_expiresIn15Minutes() throws Exception {
        String email = uniqueEmail();
        String userId = (String) registerOk(email).get("id");
        Instant before = Instant.now();

        String token = (String) json(login(email, VALID_PASSWORD)).get("accessToken");

        Jwt jwt = decoder(TEST_SECRET).decode(token);    // verifies the HS256 signature with JWT_SECRET
        assertThat(jwt.getHeaders()).containsEntry("alg", "HS256");
        assertThat(jwt.getSubject()).isEqualTo(userId);
        assertThat(jwt.getIssuedAt()).isBetween(before.minusSeconds(5), Instant.now().plusSeconds(5));
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(15));
    }

    // AC-001-07 / users-service CLAUDE.md: claims sub, iat, exp, iss only; iss = homebanking-users
    @Test
    void login_token_hasExactlySubIatExpIssClaims_andNoPersonalData() throws Exception {
        String email = uniqueEmail();
        String dni = uniqueDni();
        registerOk(email, "Personal Name", dni, VALID_PASSWORD);

        String token = (String) json(login(email, VALID_PASSWORD)).get("accessToken");

        Jwt jwt = decoder(TEST_SECRET).decode(token);
        assertThat(jwt.getClaims()).containsOnlyKeys("sub", "iat", "exp", "iss");
        assertThat(jwt.getClaimAsString("iss")).isEqualTo("homebanking-users");
        String payload = decodedPart(token, 1);
        assertThat(payload).doesNotContain(email, "Personal Name", dni, VALID_PASSWORD, "$2");
        assertThat(decodedPart(token, 0)).doesNotContain(email, dni);
    }

    // AC-001-07: signed with JWT_SECRET, so another key does not validate it
    @Test
    void login_token_doesNotValidateWithAnotherSecret() throws Exception {
        String email = uniqueEmail();
        registerOk(email);
        String token = (String) json(login(email, VALID_PASSWORD)).get("accessToken");

        assertThatThrownBy(() -> decoder("another-fake-secret-for-tests-0032").decode(token))
                .isInstanceOf(JwtException.class);
    }

    // AC-001-08 / D-001-03: errorCode UNAUTHORIZED (not INVALID_CREDENTIALS)
    @Test
    void login_wrongPasswordAndUnknownEmail_returnIdentical401Responses() throws Exception {
        String email = uniqueEmail();
        registerOk(email);

        MvcResult wrongPassword = login(email, "WrongPassw0rd");
        MvcResult unknownEmail = login(uniqueEmail(), "WrongPassw0rd");

        assertProblem(wrongPassword, 401, "UNAUTHORIZED");
        assertProblem(unknownEmail, 401, "UNAUTHORIZED");
        assertThat(unknownEmail.getResponse().getContentType()).isEqualTo(wrongPassword.getResponse().getContentType());
        assertThat(content(unknownEmail)).isEqualTo(content(wrongPassword));
        assertThat(content(wrongPassword)).doesNotContain(email, "WrongPassw0rd");
        assertThat(wrongPassword.getResponse().getHeaderNames())
                .containsExactlyInAnyOrderElementsOf(unknownEmail.getResponse().getHeaderNames());
    }

    // AC-001-08: the right password of ANOTHER user is still a plain wrong password
    @Test
    void login_withAnotherUsersPassword_returnsSame401() throws Exception {
        String emailA = uniqueEmail();
        String emailB = uniqueEmail();
        registerOk(emailA, "User A", uniqueDni(), "PasswordOfA1");
        registerOk(emailB, "User B", uniqueDni(), "PasswordOfB1");

        MvcResult cross = login(emailA, "PasswordOfB1");
        MvcResult unknown = login(uniqueEmail(), "PasswordOfB1");

        assertProblem(cross, 401, "UNAUTHORIZED");
        assertThat(content(cross)).isEqualTo(content(unknown));
    }

    // users-service CLAUDE.md: roughly the same response time (BCrypt runs against a dummy hash). Coarse check only:
    // a login that skips BCrypt for an unknown email would be orders of magnitude faster.
    @Test
    void login_unknownEmail_takesRoughlyAsLongAsWrongPassword() throws Exception {
        String email = uniqueEmail();
        registerOk(email);
        for (int i = 0; i < 3; i++) {                       // warm up
            login(email, "WrongPassw0rd");
            login(uniqueEmail(), "WrongPassw0rd");
        }

        long wrongPassword = medianNanos(() -> login(email, "WrongPassw0rd"));
        long unknownEmail = medianNanos(() -> login(uniqueEmail(), "WrongPassw0rd"));

        assertThat(unknownEmail)
                .as("unknown email %d ms vs wrong password %d ms", unknownEmail / 1_000_000, wrongPassword / 1_000_000)
                .isGreaterThan(wrongPassword / 4);
    }

    // AC-001-07: every successful login issues a valid token for the same user
    @Test
    void login_twice_bothTokensValidForSameUser() throws Exception {
        String email = uniqueEmail();
        String userId = (String) registerOk(email).get("id");

        Jwt first = decoder(TEST_SECRET).decode((String) json(login(email, VALID_PASSWORD)).get("accessToken"));
        Jwt second = decoder(TEST_SECRET).decode((String) json(login(email, VALID_PASSWORD)).get("accessToken"));

        assertThat(first.getSubject()).isEqualTo(userId);
        assertThat(second.getSubject()).isEqualTo(userId);
    }

    private interface Call {
        void run() throws Exception;
    }

    private static long medianNanos(Call call) throws Exception {
        List<Long> times = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            long start = System.nanoTime();
            call.run();
            times.add(System.nanoTime() - start);
        }
        times.sort(Long::compare);
        return times.get(times.size() / 2);
    }
}
