package com.homebanking.fixeddeposits.application.service;

import com.homebanking.fixeddeposits.application.port.in.OfferQuery;
import com.homebanking.fixeddeposits.domain.Currency;
import com.homebanking.fixeddeposits.domain.Money;
import com.homebanking.fixeddeposits.domain.RateTable;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import com.homebanking.fixeddeposits.domain.DayLength;

/** The rate table and simulations. Never writes anything. */
@Service
public class OfferService implements OfferQuery {

    private final RateTable rateTable;
    private final Clock clock;
    private final DayLength dayLength;

    public OfferService(RateTable rateTable, Clock clock, DayLength dayLength) {
        this.rateTable = rateTable;
        this.clock = clock;
        this.dayLength = dayLength;
    }

    @Override
    public RateTable rates() {
        return rateTable;
    }

    @Override
    public Simulation quote(Currency currency, BigDecimal amount, int termDays) {
        Money principal = Money.requested(amount, currency);
        RateTable.Quote quote = rateTable.quote(principal, termDays);
        return new Simulation(currency, principal.amount(), termDays, quote,
                dayLength.maturityFrom(clock.instant(), termDays));
    }
}
