package com.homebanking.transfers.application.port.in;

import com.homebanking.transfers.domain.Transfer;

public interface StartTransferUseCase {

    /**
     * Validates against the accounts replica (source owned by the caller, destination exists, not the same account,
     * same currency), saves the transfer in {@code PENDING} and the {@code DebitAccount} command, in one transaction.
     *
     * @throws com.homebanking.transfers.domain.AccountNotFoundException     source unknown or not the caller's
     * @throws com.homebanking.transfers.domain.DestinationNotFoundException destination unknown
     * @throws com.homebanking.transfers.domain.SameAccountException         source equals destination
     * @throws com.homebanking.transfers.domain.CurrencyMismatchException    different currencies
     * @throws com.homebanking.transfers.domain.InvalidAmountException       amount breaks the money rules
     */
    Transfer start(StartTransferCommand command);
}
