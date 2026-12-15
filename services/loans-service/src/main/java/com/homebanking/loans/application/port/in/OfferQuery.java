package com.homebanking.loans.application.port.in;

import com.homebanking.loans.domain.AmortizationSchedule;
import com.homebanking.loans.domain.LoanOffer;

import java.math.BigDecimal;

/** What the bank offers and simulations. Stores nothing, sends nothing. */
public interface OfferQuery {

    LoanOffer offer();

    /**
     * A simulation (SPEC-014 {@code GET /quote}). Same term and amount rules as {@link CreateLoanUseCase}.
     *
     * @throws com.homebanking.loans.domain.TermNotOfferedException     term not offered
     * @throws com.homebanking.loans.domain.AmountBelowMinimumException under the minimum
     * @throws com.homebanking.loans.domain.AmountAboveMaximumException above the maximum
     */
    Simulation quote(BigDecimal amount, int termMonths);

    record Simulation(BigDecimal amount, int termMonths, BigDecimal annualRate, AmortizationSchedule schedule) {
    }
}
