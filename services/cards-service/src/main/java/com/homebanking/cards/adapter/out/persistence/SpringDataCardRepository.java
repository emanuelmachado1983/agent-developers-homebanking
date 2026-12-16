package com.homebanking.cards.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface SpringDataCardRepository extends JpaRepository<CardJpaEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CardJpaEntity c where c.id = :id")
    Optional<CardJpaEntity> findByIdForUpdate(@Param("id") UUID id);

    Optional<CardJpaEntity> findByOwnerId(UUID ownerId);

    /** Ids of the cards whose closing date passed, the most overdue first. */
    @Query("select c.id from CardJpaEntity c where c.nextClosingAt <= :now order by c.nextClosingAt asc, c.id asc")
    List<UUID> findDueForClosingIds(@Param("now") Instant now, Pageable pageable);
}
