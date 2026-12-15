package com.homebanking.loans.adapter.out.persistence;

import com.homebanking.loans.application.port.in.LoansPage;
import com.homebanking.loans.application.port.out.LoanPort;
import com.homebanking.loans.domain.ActiveLoanExistsException;
import com.homebanking.loans.domain.Loan;
import com.homebanking.loans.domain.LoanStatus;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
class LoanPersistenceAdapter implements LoanPort {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final SpringDataLoanRepository repository;

    LoanPersistenceAdapter(SpringDataLoanRepository repository) {
        this.repository = repository;
    }

    @Override
    public Loan save(Loan loan) {
        Optional<LoanJpaEntity> existing = repository.findById(loan.id());
        if (existing.isPresent()) {
            existing.get().apply(loan);
            return repository.save(existing.get()).toDomain();
        }
        try {
            // Flushed now: the unique "active loan per owner" constraint must fail here, not at commit.
            return repository.saveAndFlush(LoanJpaEntity.from(loan)).toDomain();
        } catch (DataIntegrityViolationException e) {
            throw new ActiveLoanExistsException();
        }
    }

    @Override
    public Optional<Loan> findById(UUID id) {
        return repository.findById(id).map(LoanJpaEntity::toDomain);
    }

    @Override
    public Optional<Loan> findByIdForUpdate(UUID id) {
        return repository.findByIdForUpdate(id).map(LoanJpaEntity::toDomain);
    }

    @Override
    public boolean existsActiveByOwner(UUID ownerId) {
        return repository.existsByActiveOwnerId(ownerId);
    }

    @Override
    public List<UUID> findTimedOutIds(Instant now, int limit) {
        return repository.findTimedOutIds(List.of(LoanStatus.PENDING, LoanStatus.ACTIVE), now,
                PageRequest.of(0, limit));
    }

    @Override
    public List<UUID> findDueForCollectionIds(Instant now, int limit) {
        return repository.findDueForCollectionIds(LoanStatus.ACTIVE, now, PageRequest.of(0, limit));
    }

    @Override
    public LoansPage findByOwner(UUID ownerId, int page, int size) {
        Page<LoanJpaEntity> result = repository.findByOwnerId(ownerId, PageRequest.of(page, size, NEWEST_FIRST));
        return new LoansPage(result.getContent().stream().map(LoanJpaEntity::toDomain).toList(), page, size,
                result.getTotalElements(), result.getTotalPages());
    }
}
