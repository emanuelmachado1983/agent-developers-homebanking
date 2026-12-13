package com.homebanking.fixeddeposits.adapter.in.web;

/** A request field that breaks a rule (400 VALIDATION_ERROR). The message never contains the value. */
class RequestValidationException extends RuntimeException {

    private final String field;

    RequestValidationException(String field, String message) {
        super(message);
        this.field = field;
    }

    String field() {
        return field;
    }
}
