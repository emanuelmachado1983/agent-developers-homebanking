package com.homebanking.transfers.application.port.in;

/** SPEC-008: re-sends the command of the saga steps whose reply did not arrive in time, or gives up. */
public interface TransferTimeoutUseCase {

    /**
     * One scan: handles the due transfers (at most the configured batch size), each one in its own transaction. A
     * failure on one transfer is logged and does not stop the others.
     *
     * @return how many transfers were changed (re-sent or given up)
     */
    int resendDueCommands();
}
