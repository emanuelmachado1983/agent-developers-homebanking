package com.homebanking.payments.adapter.in.web;

/** Missing or invalid {@code X-User-Id}. */
class UnauthorizedException extends RuntimeException {

    UnauthorizedException() {
        super("Authentication is required");
    }
}
