package com.homebanking.movements.domain;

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

    private final BigDecimal amount;
    private final Currency currency;

    private Money(BigDecimal amount, Currency currency) {
        this.amount = amount;
        this.currency = currency;
    }

    /** @throws InvalidMovementDataException if the amount is null, negative or has more than 2 decimals */
    public static Money of(BigDecimal amount, Currency currency) {
        Objects.requireNonNull(currency, "currency must not be null");
        if (amount == null) {
            throw new InvalidMovementDataException("Amount must not be null");
        }
        if (amount.scale() > SCALE && amount.stripTrailingZeros().scale() > SCALE) {
            throw new InvalidMovementDataException("Amount must have at most " + SCALE + " decimals");
        }
        if (amount.signum() < 0) {
            throw new InvalidMovementDataException("Amount must not be negative");
        }
        return new Money(amount.setScale(SCALE, ROUNDING), currency);
    }

    public BigDecimal amount() {
        return amount;
    }

    public Currency currency() {
        return currency;
    }

    public boolean isPositive() {
        return amount.signum() > 0;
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
