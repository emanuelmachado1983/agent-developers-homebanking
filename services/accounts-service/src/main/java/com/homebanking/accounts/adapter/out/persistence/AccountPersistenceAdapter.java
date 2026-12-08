package com.homebanking.accounts.adapter.out.persistence;

import com.homebanking.accounts.application.port.out.AccountNumberGenerator;
import com.homebanking.accounts.application.port.out.LoadAccountPort;
import com.homebanking.accounts.application.port.out.SaveAccountPort;
import com.homebanking.accounts.domain.Account;
import com.homebanking.accounts.domain.AccountAlreadyExistsException;
import com.homebanking.accounts.domain.AccountType;
import com.homebanking.accounts.domain.Currency;
import com.homebanking.accounts.domain.Money;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
class AccountPersistenceAdapter implements LoadAccountPort, SaveAccountPort, AccountNumberGenerator {

    private static final long ACCOUNT_NUMBER_BOUND = 10_000_000_000L;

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

    /** The unique (owner, type, currency) constraint is the safety net for two concurrent openings. */
    @Override
    public Account create(Account account) {
        AccountJpaEntity entity = new AccountJpaEntity(account.accountNumber(), account.ownerId(), account.type(),
                account.currency(), account.balance().amount(), account.status(), account.openedAt());
        try {
            return toDomain(repository.saveAndFlush(entity));
        } catch (DataIntegrityViolationException e) {
            throw new AccountAlreadyExistsException();
        }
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
