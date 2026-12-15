package com.homebanking.loans.adapter.in.web;

import com.homebanking.loans.application.port.in.OfferQuery;
import com.homebanking.loans.domain.Currency;

import java.util.List;

/** A simulation: nothing is stored or sent. The frontend never does arithmetic on amounts. */
record QuoteResponse(String currency, String amount, int termMonths, String annualRate, String installmentAmount,
                     String totalInterest, String totalAmount, List<Row> installments) {

    record Row(int number, String amount, String principal, String interest, String balanceAfter) {
    }

    static QuoteResponse from(OfferQuery.Simulation s) {
        return new QuoteResponse(Currency.ARS.name(), Amounts.plain(s.amount()), s.termMonths(),
                Amounts.plain(s.annualRate()), Amounts.plain(s.schedule().installmentAmount()),
                Amounts.plain(s.schedule().totalInterest()), Amounts.plain(s.schedule().totalAmount()),
                s.schedule().rows().stream().map(r -> new Row(r.number(), Amounts.plain(r.amount()),
                        Amounts.plain(r.principal()), Amounts.plain(r.interest()),
                        Amounts.plain(r.balanceAfter()))).toList());
    }
}
