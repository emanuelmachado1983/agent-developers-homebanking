package com.homebanking.users.adapter.out.security;

import com.homebanking.users.application.port.out.TokenIssuer;
import com.homebanking.users.domain.AccessToken;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * HS256 JWTs signed with {@code JWT_SECRET}. Claims: exactly {@code sub} (userId), {@code iat}, {@code exp} and
 * {@code iss} = {@value #ISSUER}. Fails at construction (so the service does not start) if the secret is missing or
 * shorter than {@value #MIN_SECRET_LENGTH} characters, or if the expiration is not positive.
 */
@Component
class JwtTokenIssuer implements TokenIssuer {

    static final String ISSUER = "homebanking-users";
    static final int MIN_SECRET_LENGTH = 32;

    private final JwtEncoder encoder;
    private final Duration expiration;
    private final Clock clock;

    JwtTokenIssuer(JwtProperties properties, Clock clock) {
        String secret = properties.secret();
        if (secret == null || secret.isBlank() || secret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException(
                    "JWT_SECRET must be set and be at least " + MIN_SECRET_LENGTH + " characters long");
        }
        if (properties.expirationMinutes() <= 0) {
            throw new IllegalStateException("app.jwt.expiration-minutes must be greater than 0");
        }
        this.encoder = NimbusJwtEncoder
                .withSecretKey(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"))
                .algorithm(MacAlgorithm.HS256)
                .build();
        this.expiration = Duration.ofMinutes(properties.expirationMinutes());
        this.clock = clock;
    }

    @Override
    public AccessToken issueFor(UUID userId) {
        Instant issuedAt = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(userId.toString())
                .issuedAt(issuedAt)
                .expiresAt(issuedAt.plus(expiration))
                .issuer(ISSUER)
                .build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return new AccessToken(token, expiration.toSeconds());
    }
}
