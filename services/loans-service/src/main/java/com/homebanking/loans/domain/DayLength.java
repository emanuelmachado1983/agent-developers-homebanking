package com.homebanking.loans.domain;

import java.time.Duration;
import java.time.Instant;

/**
 * How long one "day" lasts (D-014-09): {@code 1d} by default, shorter for demos. A month is 30 days. It only changes
 * <em>when</em> things happen, never the amounts: the amortization uses months, never elapsed time.
 */
public record DayLength(Duration value) {

    public static final int DAYS_PER_MONTH = 30;

    public DayLength {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException("loans.day-length must be greater than 0");
        }
    }

    /** {@code from + months x 30 x day-length}. */
    public Instant afterMonths(Instant from, int months) {
        return from.plus(value.multipliedBy((long) months * DAYS_PER_MONTH));
    }

    /** {@code from + 1 x day-length}: when an overdue installment may be tried again. */
    public Instant afterOneDay(Instant from) {
        return from.plus(value);
    }
}
