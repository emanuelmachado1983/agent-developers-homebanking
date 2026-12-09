package com.homebanking.accounts.adapter.out.persistence;

import com.homebanking.accounts.application.port.out.OperationLogPort;
import com.homebanking.accounts.domain.Currency;
import com.homebanking.accounts.domain.Money;
import com.homebanking.accounts.domain.OperationOutcome;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

@Component
class OperationLogPersistenceAdapter implements OperationLogPort {

    private final SpringDataAppliedOperationRepository repository;
    private final EntityManager entityManager;
    private final Clock clock;

    OperationLogPersistenceAdapter(SpringDataAppliedOperationRepository repository, EntityManager entityManager,
                                   Clock clock) {
        this.repository = repository;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    @Override
    public Optional<OperationOutcome> find(UUID operationId) {
        return repository.findById(operationId).map(OperationLogPersistenceAdapter::toDomain);
    }

    /**
     * {@code persist} + flush (never merge): a second outcome for the same operationId fails right away on the
     * primary key instead of overwriting the first one, and the whole transaction rolls back.
     */
    @Override
    public void save(OperationOutcome outcome) {
        entityManager.persist(new AppliedOperationJpaEntity(outcome.operationId(), outcome.sagaId(),
                outcome.accountNumber(), outcome.kind(),
                outcome.amount() == null ? null : outcome.amount().amount(),
                outcome.balanceAfter() == null ? null : outcome.balanceAfter().amount(),
                outcome.amount() == null ? null : outcome.amount().currency().name(),
                outcome.reason(), clock.instant()));
        entityManager.flush();
    }

    private static OperationOutcome toDomain(AppliedOperationJpaEntity e) {
        Currency currency = e.getCurrency() == null ? null : Currency.valueOf(e.getCurrency());
        return new OperationOutcome(e.getOperationId(), e.getSagaId(), e.getAccountNumber(), e.getKind(),
                e.getAmount() == null ? null : Money.of(e.getAmount(), currency),
                e.getBalanceAfter() == null ? null : Money.of(e.getBalanceAfter(), currency),
                e.getReason());
    }
}
