package com.homebanking.loans.domain;

/** Unknown loan, or one that belongs to another user (404 LOAN_NOT_FOUND, identical). */
public class LoanNotFoundException extends RuntimeException {

    public LoanNotFoundException() {
        super("LoanNotFoundException");
    }
}
