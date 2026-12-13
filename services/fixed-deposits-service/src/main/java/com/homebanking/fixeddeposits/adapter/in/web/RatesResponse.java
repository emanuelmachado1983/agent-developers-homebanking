package com.homebanking.fixeddeposits.adapter.in.web;

import com.homebanking.fixeddeposits.domain.Currency;
import com.homebanking.fixeddeposits.domain.Money;
import com.homebanking.fixeddeposits.domain.RateTable;

import java.util.ArrayList;
import java.util.List;

/** What the bank offers: terms, rate per currency and term, limits per currency (currencies ARS then USD). */
record RatesResponse(List<Integer> terms, List<Rate> rates, List<Limit> limits) {

    record Rate(String currency, int termDays, String annualRate) {
    }

    record Limit(String currency, String minimumAmount, String maximumAmount) {
    }

    static RatesResponse from(RateTable table) {
        List<Rate> rates = new ArrayList<>();
        List<Limit> limits = new ArrayList<>();
        for (Currency currency : Currency.values()) {
            for (int term : table.terms().stream().sorted().toList()) {
                rates.add(new Rate(currency.name(), term, FixedDepositResponse.plain(table.annualRate(currency, term))));
            }
            limits.add(new Limit(currency.name(), FixedDepositResponse.plain(table.minimum(currency).amount()),
                    FixedDepositResponse.plain(Money.MAX_REQUESTED)));
        }
        return new RatesResponse(table.terms(), rates, limits);
    }
}
