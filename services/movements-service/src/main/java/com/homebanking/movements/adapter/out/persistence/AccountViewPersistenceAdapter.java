package com.homebanking.movements.adapter.out.persistence;

import com.homebanking.movements.application.port.out.AccountViewPort;
import com.homebanking.movements.domain.AccountView;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Component
class AccountViewPersistenceAdapter implements AccountViewPort {

    private final SpringDataAccountViewRepository repository;

    AccountViewPersistenceAdapter(SpringDataAccountViewRepository repository) {
        this.repository = repository;
    }

    @Override
    public boolean saveIfAbsent(AccountView account) {
        AccountViewId id = new AccountViewId(account.accountNumber(), account.ownerId());
        if (repository.existsById(id)) {
            return false;
        }
        repository.save(AccountViewJpaEntity.from(account));
        return true;
    }

    @Override
    public boolean exists(String accountNumber, UUID ownerId) {
        return repository.existsById(new AccountViewId(accountNumber, ownerId));
    }

    @Override
    public List<AccountView> find(UUID ownerId, Collection<String> accountNumbers) {
        return repository.findByOwnerAndNumbers(ownerId, accountNumbers).stream()
                .map(AccountViewJpaEntity::toDomain).toList();
    }
}
