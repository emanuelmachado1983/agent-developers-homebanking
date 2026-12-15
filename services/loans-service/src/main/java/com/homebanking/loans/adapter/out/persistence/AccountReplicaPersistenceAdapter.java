package com.homebanking.loans.adapter.out.persistence;

import com.homebanking.loans.application.port.out.AccountReplicaPort;
import com.homebanking.loans.domain.AccountReplica;
import org.springframework.stereotype.Component;

import java.util.Optional;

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
    public void upsert(AccountReplica account) {
        repository.findById(account.accountNumber()).ifPresentOrElse(
                existing -> existing.apply(account),
                () -> repository.save(AccountReplicaJpaEntity.from(account)));
    }
}
