package com.homebanking.cards.domain;

/** Unknown statement number (404 STATEMENT_NOT_FOUND). */
public class StatementNotFoundException extends RuntimeException {

    public StatementNotFoundException() {
        super("StatementNotFoundException");
    }
}
