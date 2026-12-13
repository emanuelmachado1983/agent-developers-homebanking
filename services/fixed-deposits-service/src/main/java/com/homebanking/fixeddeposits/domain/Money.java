package com.homebanking.fixeddeposits.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Amount + currency. Always scale 2 ({@link RoundingMode#HALF_EVEN}; more than 2 decimals is rejected, never rounded),
 * never negative. Compare amounts with {@code compareTo}, never {@code equals}.
 */
public final class Money {

    public static final int SCALE = 2;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_EVEN;
    /** Largest amount a single operation may request (docs/CONVENTIONS.md); also the largest payout (D-010-08). */
    public static final BigDecimal MAX_REQUESTED = new BigDecimal("1000000.00");

    private final BigDecimal amount;
    private final Currency currency;

    private Money(BigDecimal amount, Currency currency) {
        this.amount = amount;
        this.currency = currency;
    }

    /** @throws InvalidAmountException if the amount is null, negative or has more than 2 decimals */
    public static Money of(BigDecimal amount, Currency currency) {
        Objects.requireNonNull(currency, "currency must not be null");
        if (amount == null) {
            throw new InvalidAmountException("must not be null");
        }
        if (amount.scale() > SCALE && amount.stripTrailingZeros().scale() > SCALE) {
            throw new InvalidAmountException("must have at most " + SCALE + " decimals");
        }
        if (amount.signum() < 0) {
            throw new InvalidAmountException("must not be negative");
        }
        return new Money(amount.setScale(SCALE, ROUNDING), currency);
    }

    /** A requested amount: {@link #of} rules plus {@code > 0} and {@code <=} {@link #MAX_REQUESTED}. */
    public static Money requested(BigDecimal amount, Currency currency) {
        if (amount != null && amount.stripTrailingZeros().scale() <= SCALE && amount.signum() <= 0) {
            throw new InvalidAmountException("must be greater than 0");
        }
        Money money = of(amount, currency);
        if (money.amount.compareTo(MAX_REQUESTED) > 0) {
            throw new InvalidAmountException("must be at most " + MAX_REQUESTED.toPlainString());
        }
        return money;
    }

    public Money plus(Money other) {
        if (currency != other.currency) {
            throw new IllegalArgumentException("currencies differ");
        }
        return new Money(amount.add(other.amount), currency);
    }

    public boolean isLessThan(Money other) {
        return amount.compareTo(other.amount) < 0;
    }

    public boolean isGreaterThanMaximum() {
        return amount.compareTo(MAX_REQUESTED) > 0;
    }

    public BigDecimal amount() {
        return amount;
    }

    public Currency currency() {
        return currency;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Money other && currency == other.currency && amount.compareTo(other.amount) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(amount.stripTrailingZeros(), currency);
    }

    @Override
    public String toString() {
        return amount.toPlainString() + " " + currency;
    }
}
