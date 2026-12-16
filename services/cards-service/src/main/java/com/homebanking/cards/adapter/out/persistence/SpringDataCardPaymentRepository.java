package com.homebanking.cards.adapter.out.persistence;

import com.homebanking.cards.domain.CardPaymentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface SpringDataCardPaymentRepository extends JpaRepository<CardPaymentJpaEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from CardPaymentJpaEntity p where p.id = :id")
    Optional<CardPaymentJpaEntity> findByIdForUpdate(@Param("id") UUID id);

    boolean existsByCardIdAndStatus(UUID cardId, CardPaymentStatus status);

    /** Ids of the PENDING payments whose deadline passed, the most overdue first. */
    @Query("select p.id from CardPaymentJpaEntity p where p.status = :status and p.nextTimeoutAt <= :now "
            + "order by p.nextTimeoutAt asc, p.id asc")
    List<UUID> findTimedOutIds(@Param("status") CardPaymentStatus status, @Param("now") Instant now,
                               Pageable pageable);

    @Query("select sum(p.amount) from CardPaymentJpaEntity p "
            + "where p.cardId = :cardId and p.status = :status and p.createdAt > :after")
    BigDecimal sumAfter(@Param("cardId") UUID cardId, @Param("status") CardPaymentStatus status,
                        @Param("after") Instant after);

    @Query("select sum(p.amount) from CardPaymentJpaEntity p "
            + "where p.cardId = :cardId and p.status = :status and p.createdAt > :after and p.createdAt <= :until")
    BigDecimal sumBetween(@Param("cardId") UUID cardId, @Param("status") CardPaymentStatus status,
                          @Param("after") Instant after, @Param("until") Instant until);

    @Query("select p from CardPaymentJpaEntity p "
            + "where p.cardId = :cardId and p.status = :status and p.createdAt > :after and p.createdAt <= :until "
            + "order by p.createdAt asc, p.id asc")
    List<CardPaymentJpaEntity> findBetween(@Param("cardId") UUID cardId, @Param("status") CardPaymentStatus status,
                                           @Param("after") Instant after, @Param("until") Instant until);

    Page<CardPaymentJpaEntity> findByCardId(UUID cardId, Pageable pageable);
}
