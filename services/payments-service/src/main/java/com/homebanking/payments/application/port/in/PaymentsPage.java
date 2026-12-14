package com.homebanking.payments.application.port.in;

import com.homebanking.payments.domain.Payment;

import java.util.List;

/** One page of payments, newest first. */
public record PaymentsPage(List<Payment> content, int page, int size, long totalElements, int totalPages) {

    public PaymentsPage {
        content = List.copyOf(content);
    }
}
