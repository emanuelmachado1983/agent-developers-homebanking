package com.homebanking.accounts.application.port.in;

import com.homebanking.accounts.domain.LedgerEntry;

/**
 * Deposits and withdrawals (cash at a branch). Each one locks the account, changes the balance, records the ledger
 * entry and its {@code LedgerEntryRecorded.v1} in one transaction.
 */
public interface CashOperationUseCase {

    /** @throws com.homebanking.accounts.domain.AccountNotFoundException if missing or not owned */
    LedgerEntry deposit(CashOperationCommand command);

    /**
     * @throws com.homebanking.accounts.domain.AccountNotFoundException   if missing or not owned
     * @throws com.homebanking.accounts.domain.InsufficientFundsException if the amount is above the balance
     */
    LedgerEntry withdraw(CashOperationCommand command);
}
