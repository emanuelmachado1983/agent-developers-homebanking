package com.homebanking.accounts.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface SpringDataAppliedOperationRepository extends JpaRepository<AppliedOperationJpaEntity, UUID> {
}
