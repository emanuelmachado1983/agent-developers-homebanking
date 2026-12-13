package com.homebanking.fixeddeposits.application.port.in;

/** SPEC-008 rules: re-sends the command of the steps whose reply did not arrive in time, or gives up. */
public interface FixedDepositTimeoutUseCase {

    /**
     * One scan: handles the due deposits (at most the configured batch size), each one in its own transaction. A
     * failure on one deposit is logged and does not stop the others.
     *
     * @return how many deposits were changed (re-sent or given up)
     */
    int resendDueCommands();
}
