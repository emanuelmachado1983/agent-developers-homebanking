package com.homebanking.accounts.adapter.out.persistence;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

interface SpringDataLedgerEntryRepository extends JpaRepository<LedgerEntryJpaEntity, Long> {

    List<LedgerEntryJpaEntity> findByAccountNumberOrderBySeqDesc(String accountNumber, Pageable pageable);

    long countByAccountNumber(String accountNumber);
}
