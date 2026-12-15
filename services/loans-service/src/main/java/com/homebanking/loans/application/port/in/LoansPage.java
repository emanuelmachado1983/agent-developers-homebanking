package com.homebanking.loans.application.port.in;

import com.homebanking.loans.domain.Loan;

import java.util.List;

/** One page of loans, newest first. */
public record LoansPage(List<Loan> content, int page, int size, long totalElements, int totalPages) {

    public LoansPage {
        content = List.copyOf(content);
    }
}
