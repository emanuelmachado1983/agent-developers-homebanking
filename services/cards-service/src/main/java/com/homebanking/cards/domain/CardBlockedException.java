package com.homebanking.cards.domain;

/** The card rejects purchases until the overdue minimum is covered (422 CARD_BLOCKED). */
public class CardBlockedException extends RuntimeException {

    public CardBlockedException() {
        super("CardBlockedException");
    }
}
