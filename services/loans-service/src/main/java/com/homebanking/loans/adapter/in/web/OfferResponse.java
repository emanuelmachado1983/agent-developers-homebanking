package com.homebanking.loans.adapter.in.web;

import com.homebanking.loans.domain.Currency;
import com.homebanking.loans.domain.LoanOffer;

import java.util.List;

/** What the bank offers: terms, rate per term and the amount limits (ARS only). */
record OfferResponse(String currency, List<Integer> terms, List<Rate> rates, String minimumAmount,
                     String maximumAmount) {

    record Rate(int termMonths, String annualRate) {
    }

    static OfferResponse from(LoanOffer offer) {
        return new OfferResponse(Currency.ARS.name(), offer.terms(),
                offer.terms().stream().map(t -> new Rate(t, Amounts.plain(offer.annualRate(t)))).toList(),
                Amounts.plain(offer.minimum()), Amounts.plain(offer.maximum()));
    }
}
