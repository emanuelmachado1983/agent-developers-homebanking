package com.homebanking.cards.application.port.in;

/** SPEC-008 rules: re-sends the command of the payments whose reply did not arrive in time, or gives up. */
public interface CardPaymentTimeoutUseCase {

    /**
     * One scan: handles the due payments (at most the configured batch size), each one in its own transaction. A
     * failure on one payment is logged and does not stop the others.
     *
     * @return how many payments were changed (re-sent or given up)
     */
    int resendDueCommands();
}
