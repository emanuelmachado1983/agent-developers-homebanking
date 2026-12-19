package com.homebanking.cards.application.port.in;

/** The closing job: one statement per card per run. */
public interface StatementClosingUseCase {

    /**
     * One scan: the cards whose {@code nextClosingAt} has passed (at most the configured batch size), each one in its
     * own transaction (lock, re-check, close exactly one statement). A card with a PENDING payment is skipped. A
     * failure on one card is logged and does not stop the others.
     *
     * @return how many statements were closed
     */
    int closeDueStatements();
}
