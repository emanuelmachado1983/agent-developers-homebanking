package com.homebanking.cards.domain;

/** Unknown card payment, or one of another card or user (404 CARD_PAYMENT_NOT_FOUND). */
public class CardPaymentNotFoundException extends RuntimeException {

    public CardPaymentNotFoundException() {
        super("CardPaymentNotFoundException");
    }
}
