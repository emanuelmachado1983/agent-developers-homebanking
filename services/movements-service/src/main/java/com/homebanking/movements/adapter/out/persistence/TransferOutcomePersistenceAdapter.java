package com.homebanking.movements.adapter.out.persistence;

import com.homebanking.movements.application.port.out.TransferOutcomePort;
import com.homebanking.movements.domain.TransferOutcome;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
class TransferOutcomePersistenceAdapter implements TransferOutcomePort {

    private final SpringDataTransferOutcomeRepository repository;

    TransferOutcomePersistenceAdapter(SpringDataTransferOutcomeRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<TransferOutcome> findById(UUID transferId) {
        return repository.findById(transferId).map(TransferOutcomeJpaEntity::toDomain);
    }

    @Override
    public void save(TransferOutcome outcome) {
        repository.save(TransferOutcomeJpaEntity.from(outcome));
    }

    @Override
    public List<TransferOutcome> findAllById(Collection<UUID> transferIds) {
        return repository.findAllById(transferIds).stream().map(TransferOutcomeJpaEntity::toDomain).toList();
    }
}
