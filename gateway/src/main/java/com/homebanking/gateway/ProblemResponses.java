package com.homebanking.gateway;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;

/** Writes RFC 9457 ProblemDetail bodies with an {@code errorCode} property. Only constant text: nothing from the request is echoed. */
final class ProblemResponses {

    private ProblemResponses() {
    }

    static Mono<Void> write(ServerHttpResponse response, HttpStatus status, String title, String detail, String errorCode) {
        if (response.isCommitted()) {
            return Mono.empty();
        }
        String body = "{\"type\":\"about:blank\",\"title\":\"" + title + "\",\"status\":" + status.value()
                + ",\"detail\":\"" + detail + "\",\"errorCode\":\"" + errorCode + "\"}";
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    static Mono<Void> unauthorized(ServerHttpResponse response) {
        return write(response, HttpStatus.UNAUTHORIZED, "Unauthorized", "Authentication is required or the token is invalid.",
                "UNAUTHORIZED");
    }

    static Mono<Void> serviceUnavailable(ServerHttpResponse response) {
        return write(response, HttpStatus.SERVICE_UNAVAILABLE, "Service Unavailable", "The service is temporarily unavailable.",
                "SERVICE_UNAVAILABLE");
    }
}
