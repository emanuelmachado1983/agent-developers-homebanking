package com.homebanking.payments.application.port.in;

import com.homebanking.payments.domain.Payment;

import java.util.UUID;

public interface GetPaymentsQuery {

    /** @throws com.homebanking.payments.domain.PaymentNotFoundException unknown or not the user's */
    Payment getPayment(UUID userId, UUID id);

    /** The user's payments, newest first. */
    PaymentsPage listPayments(UUID userId, int page, int size);
}
