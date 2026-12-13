package com.homebanking.fixeddeposits.adapter.in.web;

import com.homebanking.fixeddeposits.application.port.in.OfferQuery;

import java.time.Instant;

/** A simulation: nothing is stored. */
record QuoteResponse(String currency, String amount, int termDays, String annualRate, String interest,
                     String payoutAmount, Instant estimatedMaturesAt) {

    static QuoteResponse from(OfferQuery.Simulation s) {
        return new QuoteResponse(s.currency().name(), FixedDepositResponse.plain(s.amount()), s.termDays(),
                FixedDepositResponse.plain(s.quote().annualRate()),
                FixedDepositResponse.plain(s.quote().interest().amount()),
                FixedDepositResponse.plain(s.quote().payoutAmount().amount()), s.estimatedMaturesAt());
    }
}
