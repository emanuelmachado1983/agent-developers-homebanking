package com.homebanking.fixeddeposits.domain;

import java.time.Duration;

/**
 * Saga timeout policy: {@code timeout(n) = min(first * multiplier^(n-1), max)}, and how many times a step's command is
 * sent (the first send included) before the saga gives up.
 */
public record TimeoutPolicy(Duration first, double multiplier, Duration max, int maxAttempts) {

    public TimeoutPolicy {
        if (first == null || first.isNegative() || first.isZero()) {
            throw new IllegalArgumentException("first must be positive");
        }
        if (max == null || max.compareTo(first) < 0) {
            throw new IllegalArgumentException("max must not be lower than first");
        }
        if (multiplier < 1) {
            throw new IllegalArgumentException("multiplier must be at least 1");
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be at least 1");
        }
    }

    /** Defaults of SPEC-008 (D-008-03): 30 s, x2, cap 5 min, 4 attempts. */
    public static TimeoutPolicy defaults() {
        return new TimeoutPolicy(Duration.ofSeconds(30), 2, Duration.ofMinutes(5), 4);
    }

    /** How long to wait for the reply after the {@code attempt}-th send (1-based). */
    public Duration timeout(int attempt) {
        if (attempt < 1) {
            throw new IllegalArgumentException("attempt must be at least 1");
        }
        double millis = first.toMillis() * Math.pow(multiplier, attempt - 1);
        if (millis >= max.toMillis()) {
            return max;
        }
        return Duration.ofMillis((long) millis);
    }
}
