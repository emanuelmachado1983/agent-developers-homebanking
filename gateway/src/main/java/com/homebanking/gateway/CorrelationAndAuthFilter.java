package com.homebanking.gateway;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Correlation id and authentication for every request that reaches the gateway (also unrouted paths).
 * Runs after the CORS filter (see CorsConfig), which answers or rejects preflights before they get here.
 * The client's {@code X-User-Id} is always removed; the authenticated user id comes only from the token
 * {@code sub}.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class CorrelationAndAuthFilter implements WebFilter {

    static final String USER_ID = "X-User-Id";
    static final String CORRELATION_ID = "X-Correlation-Id";
    private static final Pattern UUID_PATTERN =
            Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");
    private static final String BEARER = "Bearer ";

    private final ReactiveJwtDecoder decoder;

    CorrelationAndAuthFilter(ReactiveJwtDecoder decoder) {
        this.decoder = decoder;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String clientCorrelation = request.getHeaders().getFirst(CORRELATION_ID);
        String correlationId = clientCorrelation != null && UUID_PATTERN.matcher(clientCorrelation).matches()
                ? clientCorrelation : UUID.randomUUID().toString();

        // Set at commit time so it overrides any copy coming from the backend and is also present on errors and 401s.
        exchange.getResponse().beforeCommit(() -> {
            exchange.getResponse().getHeaders().set(CORRELATION_ID, correlationId);
            return Mono.empty();
        });

        if (isPublic(request)) {
            return chain.filter(forward(exchange, correlationId, null));
        }
        String authorization = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authorization == null || authorization.length() <= BEARER.length()
                || !authorization.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            return ProblemResponses.unauthorized(exchange.getResponse());
        }
        String token = authorization.substring(BEARER.length()).trim();
        // Verify first; the forwarded chain is called outside the operators that map errors/empty to 401.
        return decoder.decode(token)
                .flatMap(jwt -> Mono.justOrEmpty(jwt.getSubject()))
                .filter(sub -> UUID_PATTERN.matcher(sub).matches())
                .onErrorResume(e -> e instanceof JwtException || e instanceof IllegalArgumentException
                        ? Mono.empty() : Mono.error(e))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(sub -> sub.isPresent()
                        ? chain.filter(forward(exchange, correlationId, sub.get()))
                        : ProblemResponses.unauthorized(exchange.getResponse()));
    }

    private static boolean isPublic(ServerHttpRequest request) {
        String path = request.getPath().pathWithinApplication().value();
        HttpMethod method = request.getMethod();
        return HttpMethod.POST.equals(method) && (path.equals("/api/auth/register") || path.equals("/api/auth/login"))
                || HttpMethod.GET.equals(method) && path.equals("/actuator/health");
    }

    private static ServerWebExchange forward(ServerWebExchange exchange, String correlationId, String userId) {
        ServerHttpRequest mutated = exchange.getRequest().mutate().headers(headers -> {
            headers.remove(USER_ID);
            headers.set(CORRELATION_ID, correlationId);
            if (userId != null) {
                headers.set(USER_ID, userId);
            }
        }).build();
        return exchange.mutate().request(mutated).build();
    }
}
