package com.homebanking.fixeddeposits.application.port.in;

import com.homebanking.fixeddeposits.domain.Currency;
import com.homebanking.fixeddeposits.domain.RateTable;

import java.math.BigDecimal;
import java.time.Instant;

/** What the bank offers and simulations. Stores nothing, sends nothing. */
public interface OfferQuery {

    RateTable rates();

    /** A simulation (SPEC-010 {@code GET /quote}). Same rules and exceptions as {@link CreateFixedDepositUseCase}. */
    Simulation quote(Currency currency, BigDecimal amount, int termDays);

    /** {@code estimatedMaturesAt = now + termDays x day-length}. */
    record Simulation(Currency currency, BigDecimal amount, int termDays, RateTable.Quote quote,
                      Instant estimatedMaturesAt) {
    }
}
