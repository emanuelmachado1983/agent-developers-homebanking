package com.homebanking.cards.adapter.out.persistence;

import com.homebanking.cards.application.port.in.PageResult;
import com.homebanking.cards.application.port.out.PurchasePort;
import com.homebanking.cards.domain.Purchase;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

@Component
class PurchasePersistenceAdapter implements PurchasePort {

    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final SpringDataPurchaseRepository repository;

    PurchasePersistenceAdapter(SpringDataPurchaseRepository repository) {
        this.repository = repository;
    }

    @Override
    public Purchase save(Purchase purchase) {
        PurchaseJpaEntity entity = repository.findById(purchase.id())
                .map(existing -> {
                    existing.apply(purchase);
                    return existing;
                })
                .orElseGet(() -> PurchaseJpaEntity.from(purchase));
        return repository.save(entity).toDomain();
    }

    @Override
    public void saveAll(List<Purchase> purchases) {
        purchases.forEach(this::save);
    }

    @Override
    public List<Purchase> findWithUnbilledInstallments(UUID cardId) {
        return repository.findByCardIdAndFullyBilledFalseOrderByCreatedAtAscIdAsc(cardId).stream()
                .map(PurchaseJpaEntity::toDomain).toList();
    }

    @Override
    public PageResult<Purchase> findByCard(UUID cardId, int page, int size) {
        Page<PurchaseJpaEntity> result = repository.findByCardId(cardId, PageRequest.of(page, size, NEWEST_FIRST));
        return new PageResult<>(result.getContent().stream().map(PurchaseJpaEntity::toDomain).toList(), page, size,
                result.getTotalElements(), result.getTotalPages());
    }
}
