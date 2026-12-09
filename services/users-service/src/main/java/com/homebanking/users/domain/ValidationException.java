package com.homebanking.users.domain;

import java.util.List;

/** One or more fields break the domain rules. Carries every failing field, never the rejected values. */
public class ValidationException extends RuntimeException {

    private final List<FieldViolation> violations;

    public ValidationException(List<FieldViolation> violations) {
        super("Invalid fields: " + violations.stream().map(FieldViolation::field).toList());
        if (violations.isEmpty()) {
            throw new IllegalArgumentException("violations must not be empty");
        }
        this.violations = List.copyOf(violations);
    }

    public List<FieldViolation> violations() {
        return violations;
    }
}
