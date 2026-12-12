package com.homebanking.movements.adapter.in.web;

import java.util.List;

/** One or more request parameters break a rule (400 VALIDATION_ERROR). Messages never contain the values. */
class RequestValidationException extends RuntimeException {

    record Violation(String field, String message) {
    }

    private final List<Violation> violations;

    RequestValidationException(List<Violation> violations) {
        super("Invalid request parameters");
        this.violations = List.copyOf(violations);
    }

    List<Violation> violations() {
        return violations;
    }
}
