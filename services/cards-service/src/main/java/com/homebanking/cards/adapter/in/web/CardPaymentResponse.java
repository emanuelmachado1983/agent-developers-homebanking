package com.homebanking.cards.adapter.in.web;

import com.homebanking.cards.domain.CardPayment;

import java.time.Instant;
import java.util.UUID;

/** A card payment. The saga internals (attempts, timeouts, attention reason) are not exposed. */
record CardPaymentResponse(UUID id, UUID cardId, String accountNumber, String amount, String status,
                           String failureReason, Instant createdAt, Instant completedAt) {

    static CardPaymentResponse from(CardPayment p) {
        return new CardPaymentResponse(p.id(), p.cardId(), p.accountNumber(), Amounts.plain(p.amount()),
                p.status().name(), p.failureReason(), p.createdAt(), p.completedAt());
    }
}
