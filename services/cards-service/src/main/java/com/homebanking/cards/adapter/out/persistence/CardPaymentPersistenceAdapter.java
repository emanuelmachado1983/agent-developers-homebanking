package com.homebanking.cards.adapter.out.persistence;

import com.homebanking.cards.application.port.in.PageResult;
import com.homebanking.cards.application.port.out.CardPaymentPort;
import com.homebanking.cards.domain.CardPayment;
import com.homebanking.cards.domain.CardPaymentStatus;
import com.homebanking.cards.domain.Money;
import jakarta.persistence.EntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
class CardPaymentPersistenceAdapter implements CardPaymentPort {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final SpringDataCardPaymentRepository repository;
    private final EntityManager entityManager;

    CardPaymentPersistenceAdapter(SpringDataCardPaymentRepository repository, EntityManager entityManager) {
        this.repository = repository;
        this.entityManager = entityManager;
    }

    @Override
    public CardPayment save(CardPayment payment) {
        CardPaymentJpaEntity entity = repository.findById(payment.id())
                .map(existing -> {
                    existing.apply(payment);
                    return existing;
                })
                .orElseGet(() -> CardPaymentJpaEntity.from(payment));
        return repository.save(entity).toDomain();
    }

    @Override
    public Optional<CardPayment> findById(UUID id) {
        return repository.findById(id).map(CardPaymentJpaEntity::toDomain);
    }

    @Override
    public Optional<CardPayment> findByIdForUpdate(UUID id) {
        // Same as CardPersistenceAdapter: refresh under the lock so a copy read earlier in the transaction is never stale.
        return repository.findByIdForUpdate(id).map(entity -> {
            entityManager.refresh(entity);
            return entity.toDomain();
        });
    }

    @Override
    public boolean existsPending(UUID cardId) {
        return repository.existsByCardIdAndStatus(cardId, CardPaymentStatus.PENDING);
    }

    @Override
    public List<UUID> findTimedOutIds(Instant now, int limit) {
        return repository.findTimedOutIds(CardPaymentStatus.PENDING, now, PageRequest.of(0, limit));
    }

    @Override
    public Money sumCompletedAfter(UUID cardId, Instant after) {
        return orZero(repository.sumAfter(cardId, CardPaymentStatus.COMPLETED, after));
    }

    @Override
    public Money sumCompletedBetween(UUID cardId, Instant after, Instant until) {
        return orZero(repository.sumBetween(cardId, CardPaymentStatus.COMPLETED, after, until));
    }

    private static Money orZero(java.math.BigDecimal sum) {
        return Money.ars(sum == null ? java.math.BigDecimal.ZERO : sum);
    }

    @Override
    public List<CardPayment> findCompletedBetween(UUID cardId, Instant after, Instant until) {
        return repository.findBetween(cardId, CardPaymentStatus.COMPLETED, after, until).stream()
                .map(CardPaymentJpaEntity::toDomain).toList();
    }

    @Override
    public PageResult<CardPayment> findByCard(UUID cardId, int page, int size) {
        Page<CardPaymentJpaEntity> result = repository.findByCardId(cardId, PageRequest.of(page, size, NEWEST_FIRST));
        return new PageResult<>(result.getContent().stream().map(CardPaymentJpaEntity::toDomain).toList(), page, size,
                result.getTotalElements(), result.getTotalPages());
    }
}
