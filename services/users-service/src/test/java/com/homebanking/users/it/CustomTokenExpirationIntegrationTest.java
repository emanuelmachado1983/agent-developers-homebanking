package com.homebanking.users.it;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC-001 JWT: exp comes from app.jwt.expiration-minutes. */
@TestPropertySource(properties = "app.jwt.expiration-minutes=5")
class CustomTokenExpirationIntegrationTest extends UsersIntegrationTestSupport {

    // AC-001-07 (expiry is configurable; 15 is the default)
    @Test
    void login_usesConfiguredExpirationMinutes() throws Exception {
        String email = uniqueEmail();
        registerOk(email);

        MvcResult result = login(email, VALID_PASSWORD);

        assertThat(json(result)).containsEntry("expiresIn", 300);
        Jwt jwt = LoginIntegrationTest.decoder(TEST_SECRET).decode((String) json(result).get("accessToken"));
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(5));
    }
}
