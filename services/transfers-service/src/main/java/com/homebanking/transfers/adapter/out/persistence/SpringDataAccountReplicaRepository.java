package com.homebanking.transfers.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface SpringDataAccountReplicaRepository extends JpaRepository<AccountReplicaJpaEntity, String> {

    List<AccountReplicaJpaEntity> findByOwnerId(UUID ownerId);
}
