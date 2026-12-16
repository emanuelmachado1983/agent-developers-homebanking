package com.homebanking.cards.domain;

/** Unknown card, or one that belongs to another user (404 CARD_NOT_FOUND, identical). */
public class CardNotFoundException extends RuntimeException {

    public CardNotFoundException() {
        super("CardNotFoundException");
    }
}
