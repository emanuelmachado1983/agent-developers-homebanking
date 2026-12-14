package com.homebanking.payments.adapter.in.web;

import com.homebanking.payments.application.port.in.PaymentsPage;

import java.util.List;

/** A page of payments, newest first. */
record PaymentsPageResponse(List<PaymentResponse> content, int page, int size, long totalElements, int totalPages) {

    static PaymentsPageResponse from(PaymentsPage page) {
        return new PaymentsPageResponse(page.content().stream().map(PaymentResponse::from).toList(), page.page(),
                page.size(), page.totalElements(), page.totalPages());
    }
}
