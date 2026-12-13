package com.homebanking.fixeddeposits.adapter.out.persistence;

import com.homebanking.fixeddeposits.application.port.in.FixedDepositsPage;
import com.homebanking.fixeddeposits.application.port.out.FixedDepositPort;
import com.homebanking.fixeddeposits.domain.FixedDeposit;
import com.homebanking.fixeddeposits.domain.FixedDepositStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
class FixedDepositPersistenceAdapter implements FixedDepositPort {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final SpringDataFixedDepositRepository repository;

    FixedDepositPersistenceAdapter(SpringDataFixedDepositRepository repository) {
        this.repository = repository;
    }

    @Override
    public FixedDeposit save(FixedDeposit deposit) {
        FixedDepositJpaEntity entity = repository.findById(deposit.id())
                .map(existing -> {
                    existing.apply(deposit);
                    return existing;
                })
                .orElseGet(() -> FixedDepositJpaEntity.from(deposit));
        return repository.save(entity).toDomain();
    }

    @Override
    public Optional<FixedDeposit> findById(UUID id) {
        return repository.findById(id).map(FixedDepositJpaEntity::toDomain);
    }

    @Override
    public Optional<FixedDeposit> findByIdForUpdate(UUID id) {
        return repository.findByIdForUpdate(id).map(FixedDepositJpaEntity::toDomain);
    }

    @Override
    public List<UUID> findTimedOutIds(Instant now, int limit) {
        List<FixedDepositStatus> waiting = Arrays.stream(FixedDepositStatus.values())
                .filter(FixedDepositStatus::isWaiting).toList();
        return repository.findTimedOutIds(waiting, now, PageRequest.of(0, limit));
    }

    @Override
    public List<UUID> findMaturedIds(Instant now, int limit) {
        return repository.findMaturedIds(FixedDepositStatus.ACTIVE, now, PageRequest.of(0, limit));
    }

    @Override
    public FixedDepositsPage findByOwner(UUID ownerId, int page, int size) {
        Page<FixedDepositJpaEntity> result = repository.findByOwnerId(ownerId, PageRequest.of(page, size, NEWEST_FIRST));
        return new FixedDepositsPage(result.getContent().stream().map(FixedDepositJpaEntity::toDomain).toList(), page,
                size, result.getTotalElements(), result.getTotalPages());
    }
}
