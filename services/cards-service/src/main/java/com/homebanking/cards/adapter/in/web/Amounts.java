package com.homebanking.cards.adapter.in.web;

import com.homebanking.cards.domain.Money;

import java.math.BigDecimal;

/** Amounts and rates in JSON are strings with exactly 2 decimals. */
final class Amounts {

    private Amounts() {
    }

    static String plain(BigDecimal value) {
        return value.setScale(Money.SCALE, Money.ROUNDING).toPlainString();
    }

    static String plain(Money money) {
        return plain(money.amount());
    }
}
