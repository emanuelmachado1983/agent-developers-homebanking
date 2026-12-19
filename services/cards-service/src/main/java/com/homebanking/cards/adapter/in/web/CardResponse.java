package com.homebanking.cards.adapter.in.web;

import com.homebanking.cards.application.port.in.CardView;
import com.homebanking.cards.domain.Card;

import java.time.Instant;
import java.util.UUID;

/** A card with its derived figures. Amounts are strings with exactly 2 decimals. */
record CardResponse(UUID id, String last4, String currency, String status, String creditLimit, String debt,
                    String availableCredit, String unbilledAmount, Instant issuedAt, Instant currentPeriodStart,
                    Instant nextClosingAt, LastStatementResponse lastStatement) {

    record LastStatementResponse(int number, Instant closingAt, Instant dueAt, String totalBalance,
                                 String minimumPayment, String paidSinceClosing, String outstanding,
                                 boolean minimumCovered) {
    }

    static CardResponse from(CardView view) {
        Card card = view.card();
        CardView.LastStatement last = view.lastStatement();
        return new CardResponse(card.id(), card.last4(), "ARS", view.status().name(), Amounts.plain(card.creditLimit()),
                Amounts.plain(card.debt()), Amounts.plain(view.availableCredit()),
                Amounts.plain(view.unbilledAmount()), card.issuedAt(), view.currentPeriodStart(),
                card.nextClosingAt(),
                last == null ? null : new LastStatementResponse(last.statement().number(),
                        last.statement().closingAt(), last.statement().dueAt(),
                        Amounts.plain(last.statement().totalBalance()),
                        Amounts.plain(last.statement().minimumPayment()), Amounts.plain(last.paidSinceClosing()),
                        Amounts.plain(last.outstanding()), last.minimumCovered()));
    }

}
