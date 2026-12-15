package com.homebanking.loans.adapter.in.web;

import com.homebanking.loans.application.port.in.LoansPage;

import java.time.Instant;
import java.util.List;

/** A page of loans, newest first. */
record LoansPageResponse(List<LoanSummaryResponse> content, int page, int size, long totalElements, int totalPages) {

    static LoansPageResponse from(LoansPage page, Instant now) {
        return new LoansPageResponse(page.content().stream().map(l -> LoanSummaryResponse.from(l, now)).toList(),
                page.page(), page.size(), page.totalElements(), page.totalPages());
    }
}
