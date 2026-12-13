package com.homebanking.fixeddeposits.domain;

import java.time.Duration;
import java.time.Instant;

/**
 * How long one "day" of a deposit lasts (D-010-04): {@code 1d} by default, shorter for demos. It only changes
 * <em>when</em> a deposit matures, never the interest.
 */
public record DayLength(Duration value) {

    public DayLength {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException("fixed-deposits.day-length must be greater than 0");
        }
    }

    /** {@code from + termDays x day-length}. */
    public Instant maturityFrom(Instant from, int termDays) {
        return from.plus(value.multipliedBy(termDays));
    }
}
