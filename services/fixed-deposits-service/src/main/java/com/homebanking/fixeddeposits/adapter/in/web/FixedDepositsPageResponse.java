package com.homebanking.fixeddeposits.adapter.in.web;

import com.homebanking.fixeddeposits.application.port.in.FixedDepositsPage;

import java.util.List;

/** A page of fixed deposits, newest first. */
record FixedDepositsPageResponse(List<FixedDepositResponse> content, int page, int size, long totalElements,
                                 int totalPages) {

    static FixedDepositsPageResponse from(FixedDepositsPage page) {
        return new FixedDepositsPageResponse(page.content().stream().map(FixedDepositResponse::from).toList(),
                page.page(), page.size(), page.totalElements(), page.totalPages());
    }
}
