package com.homebanking.accounts.application.service;

import com.homebanking.accounts.application.port.in.EntriesPage;
import com.homebanking.accounts.application.port.in.GetAccountsQuery;
import com.homebanking.accounts.application.port.in.OpenAccountUseCase;
import com.homebanking.accounts.application.port.in.OpenDefaultAccountUseCase;
import com.homebanking.accounts.application.port.out.AccountNumberTakenException;
import com.homebanking.accounts.application.port.out.LedgerPort;
import com.homebanking.accounts.application.port.out.LoadAccountPort;
import com.homebanking.accounts.domain.Account;
import com.homebanking.accounts.domain.AccountNotFoundException;
import com.homebanking.accounts.domain.AccountType;
import com.homebanking.accounts.domain.Currency;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Opening accounts (REST and {@code UserRegistered.v1}) and the read side. Each opening attempt runs in its own
 * transaction ({@link AccountOpening}); an attempt whose generated accountNumber was taken concurrently is retried
 * with a new number, up to {@link #MAX_OPEN_ATTEMPTS} times.
 */
@Service
public class AccountService implements OpenAccountUseCase, OpenDefaultAccountUseCase, GetAccountsQuery {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    static final AccountType DEFAULT_TYPE = AccountType.CAJA_AHORRO;
    static final Currency DEFAULT_CURRENCY = Currency.ARS;
    static final int MAX_OPEN_ATTEMPTS = 3;

    private final LoadAccountPort loadAccountPort;
    private final LedgerPort ledgerPort;
    private final AccountOpening accountOpening;

    AccountService(LoadAccountPort loadAccountPort, LedgerPort ledgerPort, AccountOpening accountOpening) {
        this.loadAccountPort = loadAccountPort;
        this.ledgerPort = ledgerPort;
        this.accountOpening = accountOpening;
    }

    /** Not transactional on purpose: every attempt is a new transaction. */
    @Override
    public Account open(UUID ownerId, AccountType type, Currency currency) {
        return withNewNumberOnCollision(() -> accountOpening.open(ownerId, type, currency));
    }

    /** Not transactional on purpose: every attempt is a new transaction. */
    @Override
    public void openDefaultAccount(String messageId, UUID userId) {
        withNewNumberOnCollision(() -> accountOpening.openDefault(messageId, userId, DEFAULT_TYPE, DEFAULT_CURRENCY))
                .ifPresent(account -> log.info("Default account opened: {}", account.accountNumber()));
    }

    private static <T> T withNewNumberOnCollision(Supplier<T> attempt) {
        for (int i = 1; ; i++) {
            try {
                return attempt.get();
            } catch (AccountNumberTakenException e) {
                if (i >= MAX_OPEN_ATTEMPTS) {
                    throw e;
                }
                log.info("Generated account number already taken, retrying with a new one (attempt {})", i + 1);
            }
        }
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
