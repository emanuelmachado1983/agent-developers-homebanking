package com.homebanking.transfers.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

interface SpringDataTransferRepository extends JpaRepository<TransferJpaEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TransferJpaEntity t where t.id = :id")
    Optional<TransferJpaEntity> findByIdForUpdate(@Param("id") UUID id);

    @Query("select t from TransferJpaEntity t where t.sourceAccountNumber in :accounts "
            + "or t.destinationAccountNumber in :accounts")
    Page<TransferJpaEntity> findByAccounts(@Param("accounts") Collection<String> accounts, Pageable pageable);
}
