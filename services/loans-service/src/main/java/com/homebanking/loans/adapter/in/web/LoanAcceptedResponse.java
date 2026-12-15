package com.homebanking.loans.adapter.in.web;

import com.homebanking.loans.domain.Loan;

import java.util.UUID;

/** Body of the 202: the id to follow and the initial status. */
record LoanAcceptedResponse(UUID id, String status) {

    static LoanAcceptedResponse from(Loan loan) {
        return new LoanAcceptedResponse(loan.id(), loan.status().name());
    }
}
