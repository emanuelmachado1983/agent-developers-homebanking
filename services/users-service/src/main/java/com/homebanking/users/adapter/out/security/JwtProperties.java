package com.homebanking.users.adapter.out.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code app.jwt.*}. {@code secret} comes from the {@code JWT_SECRET} environment variable
 * ({@code app.jwt.secret: ${JWT_SECRET:}} in application.yml); it is validated by {@link JwtTokenIssuer} at startup.
 * {@link #toString()} never shows the secret.
 */
@ConfigurationProperties("app.jwt")
public record JwtProperties(String secret, @DefaultValue("15") long expirationMinutes) {

    @Override
    public String toString() {
        return "JwtProperties[secret=***, expirationMinutes=" + expirationMinutes + "]";
    }
}
