package com.homebanking.payments.application.service;

import com.homebanking.payments.application.port.in.GetPaymentsQuery;
import com.homebanking.payments.application.port.in.PaymentsPage;
import com.homebanking.payments.application.port.out.PaymentPort;
import com.homebanking.payments.domain.Payment;
import com.homebanking.payments.domain.PaymentNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Visibility: the owner only. Another user's payment answers exactly like a missing one. */
@Service
public class PaymentQueryService implements GetPaymentsQuery {

    private final PaymentPort paymentPort;

    public PaymentQueryService(PaymentPort paymentPort) {
        this.paymentPort = paymentPort;
    }

    @Override
    @Transactional(readOnly = true)
    public Payment getPayment(UUID userId, UUID id) {
        return paymentPort.findById(id).filter(p -> p.ownerId().equals(userId))
                .orElseThrow(PaymentNotFoundException::new);
    }

    @Override
    @Transactional(readOnly = true)
    public PaymentsPage listPayments(UUID userId, int page, int size) {
        return paymentPort.findByOwner(userId, page, size);
    }
}
