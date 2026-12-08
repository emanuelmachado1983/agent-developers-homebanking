package com.homebanking.contracts;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Normalises amounts carried by messages to scale 2, so a record serializes as {@code "100.00"} and
 * round-trips through JSON unchanged. Never rounds silently: more than 2 decimals is rejected.
 */
public final class Amounts {

    public static final int SCALE = 2;

    private Amounts() {
    }

    /**
     * @return the amount with scale 2, or {@code null} when the amount is {@code null}
     * @throws IllegalArgumentException if the amount has more than 2 significant decimals
     */
    public static BigDecimal normalize(BigDecimal amount) {
        if (amount == null) {
            return null;
        }
        try {
            return amount.setScale(SCALE, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Amount must have at most " + SCALE + " decimals: " + amount.toPlainString());
        }
    }
}
