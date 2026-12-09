package com.homebanking.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebExceptionHandler;
import reactor.core.publisher.Mono;

import java.net.ConnectException;
import java.nio.channels.ClosedChannelException;
import java.util.concurrent.TimeoutException;

/**
 * Backend unreachable / timing out → 503 SERVICE_UNAVAILABLE; unrouted path → 404 NOT_FOUND; anything else → generic 500.
 * Never a stack trace or exception text in the response. Logs never include tokens or Authorization headers.
 */
@Component
@Order(-2)
class GatewayErrorHandler implements WebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GatewayErrorHandler.class);

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.error(ex);
        }
        if (isUnavailable(ex)) {
            log.warn("Service unavailable ({}: {}) correlationId={}", ex.getClass().getName(), ex.getMessage(),
                    correlationId(exchange));
            return ProblemResponses.serviceUnavailable(exchange.getResponse());
        }
        if (ex instanceof ResponseStatusException rse && rse.getStatusCode().is4xxClientError()) {
            HttpStatus status = HttpStatus.valueOf(rse.getStatusCode().value());
            return switch (status) {
                case NOT_FOUND -> ProblemResponses.write(exchange.getResponse(), status, "Not Found",
                        "The requested resource does not exist.", "NOT_FOUND");
                case BAD_REQUEST -> ProblemResponses.write(exchange.getResponse(), status, "Bad Request",
                        "The request is invalid.", "VALIDATION_ERROR");
                default -> ProblemResponses.write(exchange.getResponse(), status, "Request failed",
                        "The request could not be processed.", "REQUEST_FAILED");
            };
        }
        log.error("Unexpected gateway error ({}: {}) correlationId={}", ex.getClass().getName(), ex.getMessage(),
                correlationId(exchange));
        return ProblemResponses.write(exchange.getResponse(), HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error",
                "Unexpected error.", "INTERNAL_ERROR");
    }

    private static String correlationId(ServerWebExchange exchange) {
        return exchange.getRequest().getHeaders().getFirst(CorrelationAndAuthFilter.CORRELATION_ID);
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
