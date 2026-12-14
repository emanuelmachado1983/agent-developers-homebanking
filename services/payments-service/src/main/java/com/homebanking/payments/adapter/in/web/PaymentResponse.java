package com.homebanking.payments.adapter.in.web;

import com.homebanking.payments.domain.Money;
import com.homebanking.payments.domain.Payment;

import java.time.Instant;
import java.util.UUID;

/** A payment as the owner sees it. The amount is a string with exactly 2 decimals; nulls where not reached. */
record PaymentResponse(UUID id, String accountNumber, String currency, String billerId, String billerName,
                       String customerReference, String amount, String status, String failureReason,
                       Instant createdAt, Instant completedAt, Instant updatedAt) {

    static PaymentResponse from(Payment p) {
        return new PaymentResponse(p.id(), p.accountNumber(), p.currency().name(), p.billerId(), p.billerName(),
                p.customerReference(),
                p.amount().amount().setScale(Money.SCALE, Money.ROUNDING).toPlainString(), p.status().name(),
                p.failureReason(), p.createdAt(), p.completedAt(), p.updatedAt());
    }
}
