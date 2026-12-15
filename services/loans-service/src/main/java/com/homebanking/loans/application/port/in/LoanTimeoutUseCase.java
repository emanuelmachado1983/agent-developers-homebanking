package com.homebanking.loans.application.port.in;

/** SPEC-008 rules: re-sends the command of the steps whose reply did not arrive in time, or gives up. */
public interface LoanTimeoutUseCase {

    /**
     * One scan: handles the due loans (at most the configured batch size), each one in its own transaction. A failure
     * on one loan is logged and does not stop the others.
     *
     * @return how many loans were changed (re-sent or given up)
     */
    int resendDueCommands();
}
