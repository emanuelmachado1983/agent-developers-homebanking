package com.homebanking.cards.application.port.in;

import com.homebanking.cards.domain.Card;

import java.util.UUID;

public interface RequestCardUseCase {

    /**
     * Issues the caller's card (ARS, fixed limit, approved automatically).
     *
     * @throws com.homebanking.cards.domain.ArsAccountRequiredException the caller has no ARS account
     * @throws com.homebanking.cards.domain.CardAlreadyExistsException  the caller already has a card
     */
    Card requestCard(UUID ownerId);
}
