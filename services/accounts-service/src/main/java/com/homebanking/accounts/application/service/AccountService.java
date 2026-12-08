package com.homebanking.accounts.application.service;

import com.homebanking.accounts.application.port.in.EntriesPage;
import com.homebanking.accounts.application.port.in.GetAccountsQuery;
import com.homebanking.accounts.application.port.in.OpenAccountUseCase;
import com.homebanking.accounts.application.port.in.OpenDefaultAccountUseCase;
import com.homebanking.accounts.application.port.out.AccountEventPublisher;
import com.homebanking.accounts.application.port.out.AccountNumberGenerator;
import com.homebanking.accounts.application.port.out.LedgerPort;
import com.homebanking.accounts.application.port.out.LoadAccountPort;
import com.homebanking.accounts.application.port.out.ProcessedMessagePort;
import com.homebanking.accounts.application.port.out.SaveAccountPort;
import com.homebanking.accounts.domain.Account;
import com.homebanking.accounts.domain.AccountAlreadyExistsException;
import com.homebanking.accounts.domain.AccountNotFoundException;
import com.homebanking.accounts.domain.AccountType;
import com.homebanking.accounts.domain.Currency;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/** Opening accounts (REST and {@code UserRegistered.v1}) and the read side. */
@Service
public class AccountService implements OpenAccountUseCase, OpenDefaultAccountUseCase, GetAccountsQuery {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    static final AccountType DEFAULT_TYPE = AccountType.CAJA_AHORRO;
    static final Currency DEFAULT_CURRENCY = Currency.ARS;

    private final LoadAccountPort loadAccountPort;
    private final SaveAccountPort saveAccountPort;
    private final AccountNumberGenerator accountNumberGenerator;
    private final LedgerPort ledgerPort;
    private final ProcessedMessagePort processedMessagePort;
    private final AccountEventPublisher eventPublisher;
    private final Clock clock;

    public AccountService(LoadAccountPort loadAccountPort, SaveAccountPort saveAccountPort,
                          AccountNumberGenerator accountNumberGenerator, LedgerPort ledgerPort,
                          ProcessedMessagePort processedMessagePort, AccountEventPublisher eventPublisher,
                          Clock clock) {
        this.loadAccountPort = loadAccountPort;
        this.saveAccountPort = saveAccountPort;
        this.accountNumberGenerator = accountNumberGenerator;
        this.ledgerPort = ledgerPort;
        this.processedMessagePort = processedMessagePort;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    @Override
    @Transactional
    public Account open(UUID ownerId, AccountType type, Currency currency) {
        if (loadAccountPort.existsByOwnerTypeAndCurrency(ownerId, type, currency)) {
            throw new AccountAlreadyExistsException();
        }
        return openNew(ownerId, type, currency);
    }

    @Override
    @Transactional
    public void openDefaultAccount(String messageId, UUID userId) {
        if (!processedMessagePort.markProcessed(messageId)) {
            log.info("UserRegistered already processed, skipped");
            return;
        }
        if (loadAccountPort.existsByOwnerTypeAndCurrency(userId, DEFAULT_TYPE, DEFAULT_CURRENCY)) {
            log.info("Default account already exists, nothing to do");
            return;
        }
        Account account = openNew(userId, DEFAULT_TYPE, DEFAULT_CURRENCY);
        log.info("Default account opened: {}", account.accountNumber());
    }

    private Account openNew(UUID ownerId, AccountType type, Currency currency) {
        Account account = Account.open(accountNumberGenerator.nextAccountNumber(), ownerId, type, currency,
                clock.instant().truncatedTo(ChronoUnit.MICROS));
        Account saved = saveAccountPort.create(account);
        eventPublisher.accountOpened(saved);
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Account> listAccounts(UUID ownerId) {
        return loadAccountPort.findByOwner(ownerId);
    }

    @Override
    @Transactional(readOnly = true)
    public Account getAccount(UUID ownerId, String accountNumber) {
        return ownedAccount(ownerId, accountNumber);
    }

    @Override
    @Transactional(readOnly = true)
    public EntriesPage listEntries(UUID ownerId, String accountNumber, int page, int size) {
        if (page < 0 || size < 1) {
            throw new IllegalArgumentException("page must be >= 0 and size >= 1");
        }
        Account account = ownedAccount(ownerId, accountNumber);
        long total = ledgerPort.count(account.accountNumber());
        int totalPages = (int) ((total + size - 1) / size);
        return new EntriesPage(ledgerPort.findNewestFirst(account.accountNumber(), page, size), page, size, total,
                totalPages);
    }

    private Account ownedAccount(UUID ownerId, String accountNumber) {
        return loadAccountPort.findByNumber(accountNumber)
                .filter(account -> account.isOwnedBy(ownerId))
                .orElseThrow(AccountNotFoundException::new);
    }
}
