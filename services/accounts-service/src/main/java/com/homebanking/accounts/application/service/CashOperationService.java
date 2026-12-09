package com.homebanking.accounts.application.service;

import com.homebanking.accounts.application.port.in.CashOperationCommand;
import com.homebanking.accounts.application.port.in.CashOperationUseCase;
import com.homebanking.accounts.application.port.out.AccountEventPublisher;
import com.homebanking.accounts.application.port.out.LedgerPort;
import com.homebanking.accounts.application.port.out.LoadAccountPort;
import com.homebanking.accounts.application.port.out.SaveAccountPort;
import com.homebanking.accounts.domain.Account;
import com.homebanking.accounts.domain.AccountNotFoundException;
import com.homebanking.accounts.domain.EntryType;
import com.homebanking.accounts.domain.LedgerEntry;
import com.homebanking.accounts.domain.Money;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Deposits and withdrawals. One transaction: lock the account (before reading the balance) → check the owner →
 * change the balance → ledger entry → {@code LedgerEntryRecorded.v1} outbox row. Any failure rolls everything back.
 */
@Service
public class CashOperationService implements CashOperationUseCase {

    private final LoadAccountPort loadAccountPort;
    private final SaveAccountPort saveAccountPort;
    private final LedgerPort ledgerPort;
    private final AccountEventPublisher eventPublisher;
    private final Clock clock;

    public CashOperationService(LoadAccountPort loadAccountPort, SaveAccountPort saveAccountPort,
                                LedgerPort ledgerPort, AccountEventPublisher eventPublisher, Clock clock) {
        this.loadAccountPort = loadAccountPort;
        this.saveAccountPort = saveAccountPort;
        this.ledgerPort = ledgerPort;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    @Override
    @Transactional
    public LedgerEntry deposit(CashOperationCommand command) {
        Account account = lockOwnedAccount(command);
        LedgerEntry entry = account.credit(Money.requested(command.amount(), account.currency()), EntryType.DEPOSIT,
                command.description(), null, UUID.randomUUID(), now());
        return record(account, entry);
    }

    @Override
    @Transactional
    public LedgerEntry withdraw(CashOperationCommand command) {
        Account account = lockOwnedAccount(command);
        LedgerEntry entry = account.debit(Money.requested(command.amount(), account.currency()), EntryType.WITHDRAWAL,
                command.description(), null, UUID.randomUUID(), now());
        return record(account, entry);
    }

    /** The lock is taken first; another user's account is reported as missing. */
    private Account lockOwnedAccount(CashOperationCommand command) {
        return loadAccountPort.findByNumberForUpdate(command.accountNumber())
                .filter(account -> account.isOwnedBy(command.ownerId()))
                .orElseThrow(AccountNotFoundException::new);
    }

    private LedgerEntry record(Account account, LedgerEntry entry) {
        saveAccountPort.updateBalance(account);
        ledgerPort.record(entry);
        eventPublisher.ledgerEntryRecorded(account, entry);
        return entry;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
