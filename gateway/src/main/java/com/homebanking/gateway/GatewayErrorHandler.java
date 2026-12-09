package com.homebanking.gateway;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;

import java.net.ConnectException;
import java.nio.channels.ClosedChannelException;
import java.util.concurrent.TimeoutException;

/** Backend unreachable / timing out → 503 SERVICE_UNAVAILABLE; anything else → generic 500. Never a stack trace or exception text. */
@Component
@Order(-2)
class GatewayErrorHandler implements WebExceptionHandler {

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.error(ex);
        }
        if (isUnavailable(ex)) {
            return ProblemResponses.serviceUnavailable(exchange.getResponse());
        }
        if (ex instanceof ResponseStatusException rse && rse.getStatusCode().is4xxClientError()) {
            HttpStatusCode code = rse.getStatusCode();
            return ProblemResponses.write(exchange.getResponse(), HttpStatus.valueOf(code.value()),
                    "Request failed", "The request could not be processed.", "REQUEST_FAILED");
        }
        return ProblemResponses.write(exchange.getResponse(), HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error",
                "Unexpected error.", "INTERNAL_ERROR");
    }

    private static boolean isUnavailable(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof ConnectException || t instanceof TimeoutException || t instanceof ClosedChannelException
                    || t instanceof io.netty.handler.timeout.TimeoutException) {
                return true;
            }
            if (t instanceof ResponseStatusException rse) {
                int s = rse.getStatusCode().value();
                if (s == 502 || s == 503 || s == 504) {
                    return true;
                }
            }
        }
        return false;
    }
}
