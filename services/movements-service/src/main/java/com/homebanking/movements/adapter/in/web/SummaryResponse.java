package com.homebanking.movements.adapter.in.web;

import com.homebanking.movements.domain.CurrencyTotals;

import java.util.List;

/** One row per currency; currencies are never added together. */
record SummaryResponse(List<Row> totals) {

    record Row(String currency, String credits, String debits, String net, long count) {
    }

    static SummaryResponse from(List<CurrencyTotals> totals) {
        return new SummaryResponse(totals.stream()
                .map(t -> new Row(t.currency().name(), MovementResponse.plain(t.credits()),
                        MovementResponse.plain(t.debits()), MovementResponse.plain(t.net()), t.count()))
                .toList());
    }
}
