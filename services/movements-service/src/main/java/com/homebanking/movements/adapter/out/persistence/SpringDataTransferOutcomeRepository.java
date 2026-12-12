package com.homebanking.movements.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface SpringDataTransferOutcomeRepository extends JpaRepository<TransferOutcomeJpaEntity, UUID> {
}
