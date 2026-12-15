package com.homebanking.loans.application.port.in;

import com.homebanking.loans.domain.Loan;

import java.util.UUID;

public interface GetLoansQuery {

    /** @throws com.homebanking.loans.domain.LoanNotFoundException unknown or not the user's */
    Loan getLoan(UUID userId, UUID id);

    /** The user's loans, newest first. */
    LoansPage listLoans(UUID userId, int page, int size);
}
