package com.homebanking.cards.application.port.in;

import com.homebanking.cards.domain.Card;
import com.homebanking.cards.domain.CardStatus;
import com.homebanking.cards.domain.Money;
import com.homebanking.cards.domain.Statement;

import java.time.Instant;

/**
 * A card with everything derived from it at a given moment: status, available credit, unbilled amount, current period
 * and the situation of the last statement ({@code null} before the first closing).
 */
public record CardView(Card card, CardStatus status, Money availableCredit, Money unbilledAmount,
                       Instant currentPeriodStart, LastStatement lastStatement) {

    /**
     * The last closed statement: what was paid since its closing, what is still outstanding and whether the minimum is
     * covered.
     */
    public record LastStatement(Statement statement, Money paidSinceClosing, Money outstanding,
                                boolean minimumCovered) {
    }
}
