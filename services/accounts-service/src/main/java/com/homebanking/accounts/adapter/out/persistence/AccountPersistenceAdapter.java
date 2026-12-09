package com.homebanking.accounts.adapter.out.persistence;

import com.homebanking.accounts.application.port.out.AccountNumberGenerator;
import com.homebanking.accounts.application.port.out.AccountNumberTakenException;
import com.homebanking.accounts.application.port.out.LoadAccountPort;
import com.homebanking.accounts.application.port.out.SaveAccountPort;
import com.homebanking.accounts.domain.Account;
import com.homebanking.accounts.domain.AccountAlreadyExistsException;
import com.homebanking.accounts.domain.AccountType;
import com.homebanking.accounts.domain.Currency;
import com.homebanking.accounts.domain.Money;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Component
class AccountPersistenceAdapter implements LoadAccountPort, SaveAccountPort, AccountNumberGenerator {

    private static final long ACCOUNT_NUMBER_BOUND = 10_000_000_000L;
    /** Constraint names of {@link AccountJpaEntity}, lower case (drivers may report them upper case / qualified). */
    private static final String ACCOUNT_NUMBER_CONSTRAINT =
            AccountJpaEntity.UK_ACCOUNT_NUMBER.toLowerCase(Locale.ROOT);
    private static final String OWNER_TYPE_CURRENCY_CONSTRAINT =
            AccountJpaEntity.UK_OWNER_TYPE_CURRENCY.toLowerCase(Locale.ROOT);

    private final SpringDataAccountRepository repository;
    private final SecureRandom random = new SecureRandom();

    AccountPersistenceAdapter(SpringDataAccountRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<Account> findByNumber(String accountNumber) {
        if (!isAccountNumber(accountNumber)) {
            return Optional.empty();
        }
        return repository.findByAccountNumber(accountNumber).map(AccountPersistenceAdapter::toDomain);
    }

    @Override
    public Optional<Account> findByNumberForUpdate(String accountNumber) {
        if (!isAccountNumber(accountNumber)) {
            return Optional.empty();
        }
        return repository.findByAccountNumberForUpdate(accountNumber).map(AccountPersistenceAdapter::toDomain);
    }

    @Override
    public List<Account> findByOwner(UUID ownerId) {
        return repository.findByOwnerIdOrderByOpenedAtAscIdAsc(ownerId).stream()
                .map(AccountPersistenceAdapter::toDomain)
                .toList();
    }

    @Override
    public boolean existsByOwnerTypeAndCurrency(UUID ownerId, AccountType type, Currency currency) {
        return repository.existsByOwnerIdAndTypeAndCurrency(ownerId, type, currency);
    }

    /**
     * The unique constraints are the safety net for concurrent openings: (owner, type, currency) means the owner
     * already has that account; accountNumber means another opening took the generated number first (the caller
     * retries with a new one). Any other integrity violation is not translated.
     */
    @Override
    public Account create(Account account) {
        AccountJpaEntity entity = new AccountJpaEntity(account.accountNumber(), account.ownerId(), account.type(),
                account.currency(), account.balance().amount(), account.status(), account.openedAt());
        try {
            return toDomain(repository.saveAndFlush(entity));
        } catch (DataIntegrityViolationException e) {
            String constraint = violatedConstraint(e);
            if (constraint.contains(OWNER_TYPE_CURRENCY_CONSTRAINT)) {
                throw new AccountAlreadyExistsException();
            }
            if (constraint.contains(ACCOUNT_NUMBER_CONSTRAINT)) {
                throw new AccountNumberTakenException();
            }
            throw e;
        }
    }

    /**
     * The violated constraint's name as Hibernate extracted it or, when it could not, the driver's messages (which
     * name the constraint). Lower case; empty when nothing is known. Never logged: the messages carry the values.
     */
    private static String violatedConstraint(DataIntegrityViolationException e) {
        StringBuilder messages = new StringBuilder();
        for (Throwable cause = e; cause != null && cause != cause.getCause(); cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation && violation.getConstraintName() != null) {
                return violation.getConstraintName().toLowerCase(Locale.ROOT);
            }
            if (cause.getMessage() != null) {
                messages.append(cause.getMessage()).append('\n');
            }
        }
        return messages.toString().toLowerCase(Locale.ROOT);
    }

    /** The entity is the one loaded (and locked) in this transaction: no extra query. */
    @Override
    public void updateBalance(Account account) {
        AccountJpaEntity entity = repository.findById(account.id())
                .orElseThrow(() -> new IllegalStateException("Account to update is not stored"));
        entity.setBalance(account.balance().amount());
    }

    @Override
    public String nextAccountNumber() {
        while (true) {
            String candidate = String.format("%010d", random.nextLong(ACCOUNT_NUMBER_BOUND));
            if (!repository.existsByAccountNumber(candidate)) {
                return candidate;
            }
        }
    }

    private static boolean isAccountNumber(String value) {
        return value != null && Account.ACCOUNT_NUMBER_FORMAT.matcher(value).matches();
    }

    static Account toDomain(AccountJpaEntity entity) {
        return new Account(entity.getId(), entity.getAccountNumber(), entity.getOwnerId(), entity.getType(),
                entity.getCurrency(), Money.of(entity.getBalance(), entity.getCurrency()), entity.getStatus(),
                entity.getOpenedAt());
    }
}
