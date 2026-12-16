package com.homebanking.cards.adapter.in.web;

import com.homebanking.cards.domain.CardPayment;

import java.util.UUID;

/** Body of the 202: the id to follow and the initial status. */
record PaymentAcceptedResponse(UUID id, String status) {

    static PaymentAcceptedResponse from(CardPayment payment) {
        return new PaymentAcceptedResponse(payment.id(), payment.status().name());
    }
}
