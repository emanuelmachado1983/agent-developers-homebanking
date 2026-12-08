package com.homebanking.accounts.application.port.out;

import com.homebanking.accounts.domain.Account;
import com.homebanking.accounts.domain.LedgerEntry;
import com.homebanking.accounts.domain.OperationOutcome;

/** Messages produced by this service. Written to the outbox inside the caller's transaction. */
public interface AccountEventPublisher {

    /** {@code AccountOpened.v1} on {@code accounts.events}, key = accountNumber. */
    void accountOpened(Account account);

    /** {@code LedgerEntryRecorded.v1} on {@code accounts.events}, key = accountNumber. */
    void ledgerEntryRecorded(Account account, LedgerEntry entry);

    /** The reply of a debit/credit command to {@code replyTo}, key = sagaId. */
    void reply(String replyTo, OperationOutcome outcome);
}
