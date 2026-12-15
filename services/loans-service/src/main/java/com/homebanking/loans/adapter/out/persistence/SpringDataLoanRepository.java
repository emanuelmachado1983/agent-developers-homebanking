package com.homebanking.loans.adapter.out.persistence;

import com.homebanking.loans.domain.LoanStatus;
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

interface SpringDataLoanRepository extends JpaRepository<LoanJpaEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from LoanJpaEntity l where l.id = :id")
    Optional<LoanJpaEntity> findByIdForUpdate(@Param("id") UUID id);

    boolean existsByActiveOwnerId(UUID ownerId);

    /** Ids of the loans waiting for a reply whose deadline passed, the most overdue first. */
    @Query("select l.id from LoanJpaEntity l where l.status in :statuses and l.nextTimeoutAt <= :now "
            + "order by l.nextTimeoutAt asc, l.id asc")
    List<UUID> findTimedOutIds(@Param("statuses") Collection<LoanStatus> statuses, @Param("now") Instant now,
                               Pageable pageable);

    /** Ids of the ACTIVE loans whose oldest unpaid installment may be attempted, the longest waiting first. */
    @Query("select l.id from LoanJpaEntity l where l.status = :status and l.nextCollectionAt <= :now "
            + "order by l.nextCollectionAt asc, l.id asc")
    List<UUID> findDueForCollectionIds(@Param("status") LoanStatus status, @Param("now") Instant now,
                                       Pageable pageable);

    Page<LoanJpaEntity> findByOwnerId(UUID ownerId, Pageable pageable);
}
