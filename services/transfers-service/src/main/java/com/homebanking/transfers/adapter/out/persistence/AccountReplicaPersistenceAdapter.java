package com.homebanking.transfers.adapter.out.persistence;

import com.homebanking.transfers.application.port.out.AccountReplicaPort;
import com.homebanking.transfers.domain.AccountReplica;
import org.springframework.stereotype.Component;

import java.util.List;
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
    public List<AccountReplica> findByOwnerId(UUID ownerId) {
        return repository.findByOwnerId(ownerId).stream().map(AccountReplicaJpaEntity::toDomain).toList();
    }

    @Override
    public void upsert(AccountReplica account) {
        repository.findById(account.accountNumber()).ifPresentOrElse(
                existing -> existing.apply(account),
                () -> repository.save(AccountReplicaJpaEntity.from(account)));
    }
}
