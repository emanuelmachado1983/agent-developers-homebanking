package com.homebanking.users.domain;

import java.util.Objects;

/** A signed access token and its lifetime in seconds. {@link #toString()} never shows the token. */
public record AccessToken(String value, long expiresInSeconds) {

    public AccessToken {
        Objects.requireNonNull(value, "value");
        if (expiresInSeconds <= 0) {
            throw new IllegalArgumentException("expiresInSeconds must be > 0");
        }
    }

    @Override
    public String toString() {
        return "AccessToken[value=***, expiresInSeconds=" + expiresInSeconds + "]";
    }
}
