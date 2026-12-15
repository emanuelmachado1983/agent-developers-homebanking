package com.homebanking.loans.application.service;

import com.homebanking.loans.application.port.in.OfferQuery;
import com.homebanking.loans.domain.AmortizationSchedule;
import com.homebanking.loans.domain.Currency;
import com.homebanking.loans.domain.LoanOffer;
import com.homebanking.loans.domain.Money;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/** The offer and simulations. Never writes or sends anything. */
@Service
public class OfferService implements OfferQuery {

    private final LoanOffer offer;

    public OfferService(LoanOffer offer) {
        this.offer = offer;
    }

    @Override
    public LoanOffer offer() {
        return offer;
    }

    @Override
    public Simulation quote(BigDecimal amount, int termMonths) {
        Money principal = Money.of(amount, Currency.ARS);
        BigDecimal rate = offer.check(principal, termMonths);
        return new Simulation(principal.amount(), termMonths, rate,
                AmortizationSchedule.compute(principal, rate, termMonths));
    }
}
