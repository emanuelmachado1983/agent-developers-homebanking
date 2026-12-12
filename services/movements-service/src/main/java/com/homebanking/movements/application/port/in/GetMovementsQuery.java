package com.homebanking.movements.application.port.in;

import com.homebanking.movements.domain.CurrencyTotals;
import com.homebanking.movements.domain.MovementCriteria;

import java.util.List;

public interface GetMovementsQuery {

    /**
     * @param size already capped by the caller
     * @throws com.homebanking.movements.domain.AccountNotFoundException if the criteria name an account that is not
     *                                                                   the owner's
     */
    MovementsPage list(MovementCriteria criteria, int page, int size);

    /** One row per currency with movements, ordered ARS, USD. */
    List<CurrencyTotals> summary(MovementCriteria criteria);
}
