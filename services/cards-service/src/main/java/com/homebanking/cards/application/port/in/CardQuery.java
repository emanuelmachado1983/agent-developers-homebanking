package com.homebanking.cards.application.port.in;

import com.homebanking.cards.domain.CardPayment;
import com.homebanking.cards.domain.Merchant;
import com.homebanking.cards.domain.Purchase;
import com.homebanking.cards.domain.Statement;

import java.util.List;
import java.util.UUID;

/** Reads. Another user's card, statement or payment answers exactly like a missing one. */
public interface CardQuery {

    /** The catalog ordered by name. */
    List<Merchant> merchants();

    /** The caller's card, or an empty list. */
    List<CardView> listCards(UUID userId);

    /** @throws com.homebanking.cards.domain.CardNotFoundException unknown or not the user's */
    CardView getCard(UUID userId, UUID cardId);

    PageResult<Purchase> listPurchases(UUID userId, UUID cardId, int page, int size);

    PageResult<Statement> listStatements(UUID userId, UUID cardId, int page, int size);

    /** @throws com.homebanking.cards.domain.StatementNotFoundException unknown number */
    Statement getStatement(UUID userId, UUID cardId, int number);

    /** @throws com.homebanking.cards.domain.CardPaymentNotFoundException unknown, or of another card or user */
    CardPayment getPayment(UUID userId, UUID cardId, UUID paymentId);

    PageResult<CardPayment> listPayments(UUID userId, UUID cardId, int page, int size);
}
