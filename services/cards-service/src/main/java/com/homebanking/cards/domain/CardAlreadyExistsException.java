package com.homebanking.cards.domain;

/** The caller already has a card (409 CARD_ALREADY_EXISTS). */
public class CardAlreadyExistsException extends RuntimeException {

    public CardAlreadyExistsException() {
        super("CardAlreadyExistsException");
    }
}
