package com.homebanking.movements.domain;

import java.math.BigDecimal;

/** Credits, debits and count of the filtered movements of one currency. */
public record CurrencyTotals(Currency currency, BigDecimal credits, BigDecimal debits, long count) {

    public CurrencyTotals {
        credits = credits.setScale(Money.SCALE, Money.ROUNDING);
        debits = debits.setScale(Money.SCALE, Money.ROUNDING);
    }

    /** credits - debits; may be negative. */
    public BigDecimal net() {
        return credits.subtract(debits);
    }
}
