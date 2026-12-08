package com.homebanking.messaging.correlation;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Reads {@code X-Correlation-Id} into the MDC (a new UUID if missing or not a safe token) and generates a request id
 * per request, used as causation id for the messages written while handling it (D-05, D-09).
 */
public class CorrelationIdFilter extends OncePerRequestFilter implements Ordered {

    public static final String HEADER = "X-Correlation-Id";

    /** Accepts UUIDs and similar ids; anything else (too long, control characters, ...) is replaced. */
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9._:-]{1,64}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String incoming = request.getHeader(HEADER);
        String correlationId = incoming != null && SAFE_ID.matcher(incoming).matches()
                ? incoming
                : UUID.randomUUID().toString();
        String requestId = UUID.randomUUID().toString();

        String previousCorrelation = MDC.get(CorrelationContext.CORRELATION_ID);
        String previousCausation = MDC.get(CorrelationContext.CAUSATION_ID);
        MDC.put(CorrelationContext.CORRELATION_ID, correlationId);
        MDC.put(CorrelationContext.CAUSATION_ID, requestId);
        try {
            chain.doFilter(request, response);
        } finally {
            restore(CorrelationContext.CORRELATION_ID, previousCorrelation);
            restore(CorrelationContext.CAUSATION_ID, previousCausation);
        }
    }

    private static void restore(String key, String previous) {
        if (previous == null) {
            MDC.remove(key);
        } else {
            MDC.put(key, previous);
        }
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
