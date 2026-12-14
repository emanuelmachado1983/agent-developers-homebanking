package com.homebanking.payments.adapter.out.persistence;

import com.homebanking.payments.domain.PaymentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface SpringDataPaymentRepository extends JpaRepository<PaymentJpaEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PaymentJpaEntity p where p.id = :id")
    Optional<PaymentJpaEntity> findByIdForUpdate(@Param("id") UUID id);

    /** Ids of the waiting payments whose deadline passed, the most overdue first. */
    @Query("select p.id from PaymentJpaEntity p where p.status in :statuses and p.nextTimeoutAt <= :now "
            + "order by p.nextTimeoutAt asc, p.id asc")
    List<UUID> findTimedOutIds(@Param("statuses") Collection<PaymentStatus> statuses,
                               @Param("now") Instant now, Pageable pageable);

    Page<PaymentJpaEntity> findByOwnerId(UUID ownerId, Pageable pageable);
}
