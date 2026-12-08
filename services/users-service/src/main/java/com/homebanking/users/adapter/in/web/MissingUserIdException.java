package com.homebanking.users.adapter.in.web;

/** Protected endpoint called without a valid {@code X-User-Id} (normally set by the gateway). */
class MissingUserIdException extends RuntimeException {

    MissingUserIdException() {
        super("Missing or invalid X-User-Id");
    }
}
