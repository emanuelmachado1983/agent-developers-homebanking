package com.homebanking.cards.adapter.out.persistence;

import com.homebanking.cards.application.port.out.AccountReplicaPort;
import com.homebanking.cards.domain.AccountReplica;
import com.homebanking.cards.domain.Currency;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
class AccountReplicaPersistenceAdapter implements AccountReplicaPort {

    private final SpringDataAccountReplicaRepository repository;

    AccountReplicaPersistenceAdapter(SpringDataAccountReplicaRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<AccountReplica> findByAccountNumber(String accountNumber) {
        return repository.findById(accountNumber).map(AccountReplicaJpaEntity::toDomain);
    }

    @Override
    public boolean existsByOwnerAndCurrency(UUID ownerId, Currency currency) {
        return repository.existsByOwnerIdAndCurrency(ownerId, currency.name());
    }

    @Override
    public void upsert(AccountReplica account) {
        repository.findById(account.accountNumber()).ifPresentOrElse(
                existing -> existing.apply(account),
                () -> repository.save(AccountReplicaJpaEntity.from(account)));
    }
}
