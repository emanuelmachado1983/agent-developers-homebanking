package com.homebanking.transfers.adapter.out.persistence;

import com.homebanking.transfers.application.port.in.TransfersPage;
import com.homebanking.transfers.application.port.out.TransferPort;
import com.homebanking.transfers.domain.Transfer;
import com.homebanking.transfers.domain.TransferStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
class TransferPersistenceAdapter implements TransferPort {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final SpringDataTransferRepository repository;

    TransferPersistenceAdapter(SpringDataTransferRepository repository) {
        this.repository = repository;
    }

    @Override
    public Transfer save(Transfer transfer) {
        TransferJpaEntity entity = repository.findById(transfer.id())
                .map(existing -> {
                    existing.apply(transfer);
                    return existing;
                })
                .orElseGet(() -> TransferJpaEntity.from(transfer));
        return repository.save(entity).toDomain();
    }

    @Override
    public Optional<Transfer> findById(UUID id) {
        return repository.findById(id).map(TransferJpaEntity::toDomain);
    }

    @Override
    public Optional<Transfer> findByIdForUpdate(UUID id) {
        return repository.findByIdForUpdate(id).map(TransferJpaEntity::toDomain);
    }

    @Override
    public List<UUID> findDueIds(Instant now, int limit) {
        List<TransferStatus> waiting = java.util.Arrays.stream(TransferStatus.values())
                .filter(TransferStatus::isWaiting).toList();
        return repository.findDueIds(waiting, now, PageRequest.of(0, limit));
    }

    @Override
    public TransfersPage findByAccounts(Collection<String> accountNumbers, int page, int size) {
        Page<TransferJpaEntity> result =
                repository.findByAccounts(accountNumbers, PageRequest.of(page, size, NEWEST_FIRST));
        return new TransfersPage(result.getContent().stream().map(TransferJpaEntity::toDomain).toList(), page, size,
                result.getTotalElements(), result.getTotalPages());
    }
}
