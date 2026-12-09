package com.homebanking.accounts.application.service;

import com.homebanking.accounts.application.port.out.AccountEventPublisher;
import com.homebanking.accounts.application.port.out.AccountNumberGenerator;
import com.homebanking.accounts.application.port.out.LoadAccountPort;
import com.homebanking.accounts.application.port.out.ProcessedMessagePort;
import com.homebanking.accounts.application.port.out.SaveAccountPort;
import com.homebanking.accounts.domain.Account;
import com.homebanking.accounts.domain.AccountAlreadyExistsException;
import com.homebanking.accounts.domain.AccountType;
import com.homebanking.accounts.domain.Currency;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

/**
 * One attempt to open an account, in its own transaction (existence check → account with a generated number →
 * {@code AccountOpened.v1} outbox row). {@link AccountService} calls it again, in a new transaction, when the
 * generated number was taken concurrently ({@link com.homebanking.accounts.application.port.out.AccountNumberTakenException}):
 * a failed insert leaves the transaction rollback-only, so the retry cannot happen inside it.
 */
@Component
class AccountOpening {

    private static final Logger log = LoggerFactory.getLogger(AccountOpening.class);

    private final LoadAccountPort loadAccountPort;
    private final SaveAccountPort saveAccountPort;
    private final AccountNumberGenerator accountNumberGenerator;
    private final ProcessedMessagePort processedMessagePort;
    private final AccountEventPublisher eventPublisher;
    private final Clock clock;

    AccountOpening(LoadAccountPort loadAccountPort, SaveAccountPort saveAccountPort,
                   AccountNumberGenerator accountNumberGenerator, ProcessedMessagePort processedMessagePort,
                   AccountEventPublisher eventPublisher, Clock clock) {
        this.loadAccountPort = loadAccountPort;
        this.saveAccountPort = saveAccountPort;
        this.accountNumberGenerator = accountNumberGenerator;
        this.processedMessagePort = processedMessagePort;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    @Transactional
    public Account open(UUID ownerId, AccountType type, Currency currency) {
        if (loadAccountPort.existsByOwnerTypeAndCurrency(ownerId, type, currency)) {
            throw new AccountAlreadyExistsException();
        }
        return openNew(ownerId, type, currency);
    }

    /** @return the opened account, or empty when the message was already processed or the account exists */
    @Transactional
    public Optional<Account> openDefault(String messageId, UUID userId, AccountType type, Currency currency) {
        if (!processedMessagePort.markProcessed(messageId)) {
            log.info("UserRegistered already processed, skipped");
            return Optional.empty();
        }
        if (loadAccountPort.existsByOwnerTypeAndCurrency(userId, type, currency)) {
            log.info("Default account already exists, nothing to do");
            return Optional.empty();
        }
        return Optional.of(openNew(userId, type, currency));
    }

    private Account openNew(UUID ownerId, AccountType type, Currency currency) {
        Account account = Account.open(accountNumberGenerator.nextAccountNumber(), ownerId, type, currency,
                clock.instant().truncatedTo(ChronoUnit.MICROS));
        Account saved = saveAccountPort.create(account);
        eventPublisher.accountOpened(saved);
        return saved;
    }
}
