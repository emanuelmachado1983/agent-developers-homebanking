package com.homebanking.transfers.adapter.out.persistence;

import com.homebanking.transfers.domain.TransferStatus;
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

interface SpringDataTransferRepository extends JpaRepository<TransferJpaEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TransferJpaEntity t where t.id = :id")
    Optional<TransferJpaEntity> findByIdForUpdate(@Param("id") UUID id);

    /** Ids of the waiting transfers whose deadline passed, the most overdue first. */
    @Query("select t.id from TransferJpaEntity t where t.status in :statuses and t.nextTimeoutAt <= :now "
            + "order by t.nextTimeoutAt asc, t.id asc")
    List<UUID> findDueIds(@Param("statuses") Collection<TransferStatus> statuses, @Param("now") Instant now,
                          Pageable pageable);

    @Query("select t from TransferJpaEntity t where t.sourceAccountNumber in :accounts "
            + "or t.destinationAccountNumber in :accounts")
    Page<TransferJpaEntity> findByAccounts(@Param("accounts") Collection<String> accounts, Pageable pageable);
}
