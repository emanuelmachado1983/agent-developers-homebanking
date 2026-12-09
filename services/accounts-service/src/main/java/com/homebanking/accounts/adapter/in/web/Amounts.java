package com.homebanking.accounts.adapter.in.web;

import com.homebanking.accounts.domain.Money;

/** Amounts in responses: strings with exactly 2 decimals. */
final class Amounts {

    private Amounts() {
    }

    static String format(Money money) {
        return money.amount().setScale(Money.SCALE, Money.ROUNDING).toPlainString();
    }
}
