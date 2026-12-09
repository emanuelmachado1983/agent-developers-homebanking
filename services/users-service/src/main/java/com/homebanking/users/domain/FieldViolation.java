package com.homebanking.users.domain;

import java.util.Objects;

/** One invalid field: its name and a message that never echoes the rejected value. */
public record FieldViolation(String field, String message) {

    public FieldViolation {
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(message, "message");
    }
}
