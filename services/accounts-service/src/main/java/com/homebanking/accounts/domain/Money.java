package com.homebanking.accounts.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Amount + currency. Always scale 2 ({@link RoundingMode#HALF_EVEN}, never used to round silently: more than 2
 * decimals is rejected), never negative. Compare amounts with {@code compareTo}, never {@code equals}.
 */
public final class Money {

    public static final int SCALE = 2;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_EVEN;
    /** Largest amount a single operation may request (docs/CONVENTIONS.md). */
    public static final BigDecimal MAX_REQUESTED = new BigDecimal("1000000.00");

    private final BigDecimal amount;
    private final Currency currency;

    private Money(BigDecimal amount, Currency currency) {
        this.amount = amount;
        this.currency = currency;
    }

    /**
     * @return money with scale 2
     * @throws InvalidAmountException if the amount is null, negative or has more than 2 decimals
     */
    public static Money of(BigDecimal amount, Currency currency) {
        Objects.requireNonNull(currency, "currency must not be null");
        if (amount == null) {
            throw new InvalidAmountException("must not be null");
        }
        if (amount.scale() > SCALE) {
            throw new InvalidAmountException("must have at most " + SCALE + " decimals");
        }
        if (amount.signum() < 0) {
            throw new InvalidAmountException("must not be negative");
        }
        return new Money(amount.setScale(SCALE, ROUNDING), currency);
    }

    /**
     * An amount requested by an operation (deposit, withdrawal, debit, credit): {@link #of} rules plus
     * {@code > 0} and {@code <=} {@link #MAX_REQUESTED}.
     *
     * @throws InvalidAmountException if any rule is broken
     */
    public static Money requested(BigDecimal amount, Currency currency) {
        if (amount != null && amount.scale() <= SCALE && amount.signum() <= 0) {
            throw new InvalidAmountException("must be greater than 0");
        }
        Money money = of(amount, currency);
        if (money.amount.compareTo(MAX_REQUESTED) > 0) {
            throw new InvalidAmountException("must be at most " + MAX_REQUESTED.toPlainString());
        }
        return money;
    }

    public static Money zero(Currency currency) {
        return of(BigDecimal.ZERO, currency);
    }

    public Money add(Money other) {
        requireSameCurrency(other);
        return of(amount.add(other.amount), currency);
    }

    /** @throws InvalidAmountException if the result would be negative */
    public Money subtract(Money other) {
        requireSameCurrency(other);
        return of(amount.subtract(other.amount), currency);
    }

    public boolean isGreaterThan(Money other) {
        requireSameCurrency(other);
        return amount.compareTo(other.amount) > 0;
    }

    public boolean isPositive() {
        return amount.signum() > 0;
    }

    public boolean hasSameCurrency(Money other) {
        return currency == other.currency;
    }

    public BigDecimal amount() {
        return amount;
    }

    public Currency currency() {
        return currency;
    }

    private void requireSameCurrency(Money other) {
        Objects.requireNonNull(other, "other must not be null");
        if (other.currency != currency) {
            throw new CurrencyMismatchException();
        }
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
