package com.homebanking.loans.domain;

/** The user already has a loan that is {@code PENDING}, {@code ACTIVE} or {@code REQUIRES_ATTENTION} (409). */
public class ActiveLoanExistsException extends RuntimeException {

    public ActiveLoanExistsException() {
        super("ActiveLoanExistsException");
    }
}
