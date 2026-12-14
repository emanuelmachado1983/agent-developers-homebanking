package com.homebanking.payments.adapter.in.web;

import com.homebanking.payments.domain.Payment;

import java.util.UUID;

/** Body of the 202: the id to follow and the initial status. */
record PaymentAcceptedResponse(UUID id, String status) {

    static PaymentAcceptedResponse from(Payment payment) {
        return new PaymentAcceptedResponse(payment.id(), payment.status().name());
    }
}
