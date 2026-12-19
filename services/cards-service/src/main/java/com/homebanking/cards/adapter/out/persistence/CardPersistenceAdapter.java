package com.homebanking.cards.adapter.out.persistence;

import com.homebanking.cards.application.port.out.CardPort;
import com.homebanking.cards.domain.Card;
import com.homebanking.cards.domain.CardAlreadyExistsException;
import jakarta.persistence.EntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
class CardPersistenceAdapter implements CardPort {

    private final SpringDataCardRepository repository;
    private final EntityManager entityManager;

    CardPersistenceAdapter(SpringDataCardRepository repository, EntityManager entityManager) {
        this.repository = repository;
        this.entityManager = entityManager;
    }

    @Override
    public Card save(Card card) {
        Optional<CardJpaEntity> existing = repository.findById(card.id());
        if (existing.isPresent()) {
            existing.get().apply(card);
            return repository.save(existing.get()).toDomain();
        }
        try {
            // Flushed now: the unique "one card per owner" constraint must fail here, not at commit.
            return repository.saveAndFlush(CardJpaEntity.from(card)).toDomain();
        } catch (DataIntegrityViolationException e) {
            throw new CardAlreadyExistsException();
        }
    }

    @Override
    public Optional<Card> findById(UUID id) {
        return repository.findById(id).map(CardJpaEntity::toDomain);
    }

    @Override
    public Optional<Card> findByIdForUpdate(UUID id) {
        // A locking query returns the instance already in the persistence context unchanged when the row was read
        // earlier in this transaction (stale state = lost update). Refresh it once the lock is held, so the caller
        // always gets the committed state under the lock. Pending changes were flushed by the query (AUTO flush).
        return repository.findByIdForUpdate(id).map(entity -> {
            entityManager.refresh(entity);
            return entity.toDomain();
        });
    }

    @Override
    public Optional<Card> findByOwner(UUID ownerId) {
        return repository.findByOwnerId(ownerId).map(CardJpaEntity::toDomain);
    }

    @Override
    public List<UUID> findDueForClosingIds(Instant now, int limit) {
        return repository.findDueForClosingIds(now, PageRequest.of(0, limit));
    }
}
