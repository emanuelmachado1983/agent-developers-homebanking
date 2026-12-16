package com.homebanking.cards.domain;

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
    /** Largest amount a single operation may request (docs/CONVENTIONS.md, D-003-02). */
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

    /** An ARS amount ({@link #of} rules). */
    public static Money ars(BigDecimal amount) {
        return of(amount, Currency.ARS);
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

    /** Rounds a computed value (full precision) once to scale 2 HALF_EVEN. */
    public static Money rounded(BigDecimal exact, Currency currency) {
        return of(exact.setScale(SCALE, ROUNDING), currency);
    }

    public static Money zero(Currency currency) {
        return of(BigDecimal.ZERO, currency);
    }

    public Money plus(Money other) {
        requireSameCurrency(other);
        return new Money(amount.add(other.amount), currency);
    }

    /** @throws InvalidAmountException if the result would be negative */
    public Money minus(Money other) {
        requireSameCurrency(other);
        return of(amount.subtract(other.amount), currency);
    }

    /** {@code this - other}, or zero if it would be negative. */
    public Money minusFloorZero(Money other) {
        requireSameCurrency(other);
        BigDecimal result = amount.subtract(other.amount);
        return new Money(result.signum() < 0 ? BigDecimal.ZERO.setScale(SCALE) : result, currency);
    }

    public Money min(Money other) {
        return isGreaterThan(other) ? other : this;
    }

    public Money max(Money other) {
        return isLessThan(other) ? other : this;
    }

    public boolean isLessThan(Money other) {
        return amount.compareTo(other.amount) < 0;
    }

    public boolean isGreaterThan(Money other) {
        return amount.compareTo(other.amount) > 0;
    }

    public boolean isPositive() {
        return amount.signum() > 0;
    }

    public boolean isZero() {
        return amount.signum() == 0;
    }

    private void requireSameCurrency(Money other) {
        if (currency != other.currency) {
            throw new IllegalArgumentException("currencies differ");
        }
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
