package com.homebanking.cards.adapter.out.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface SpringDataPurchaseRepository extends JpaRepository<PurchaseJpaEntity, UUID> {

    List<PurchaseJpaEntity> findByCardIdAndFullyBilledFalseOrderByCreatedAtAscIdAsc(UUID cardId);

    Page<PurchaseJpaEntity> findByCardId(UUID cardId, Pageable pageable);
}
