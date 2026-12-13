package com.homebanking.fixeddeposits.adapter.out.persistence;

import com.homebanking.fixeddeposits.domain.FixedDepositStatus;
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

interface SpringDataFixedDepositRepository extends JpaRepository<FixedDepositJpaEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from FixedDepositJpaEntity d where d.id = :id")
    Optional<FixedDepositJpaEntity> findByIdForUpdate(@Param("id") UUID id);

    /** Ids of the waiting deposits whose deadline passed, the most overdue first. */
    @Query("select d.id from FixedDepositJpaEntity d where d.status in :statuses and d.nextTimeoutAt <= :now "
            + "order by d.nextTimeoutAt asc, d.id asc")
    List<UUID> findTimedOutIds(@Param("statuses") Collection<FixedDepositStatus> statuses,
                               @Param("now") Instant now, Pageable pageable);

    /** Ids of the ACTIVE deposits that matured, the oldest maturity first. */
    @Query("select d.id from FixedDepositJpaEntity d where d.status = :status and d.maturesAt <= :now "
            + "order by d.maturesAt asc, d.id asc")
    List<UUID> findMaturedIds(@Param("status") FixedDepositStatus status, @Param("now") Instant now,
                              Pageable pageable);

    Page<FixedDepositJpaEntity> findByOwnerId(UUID ownerId, Pageable pageable);
}
