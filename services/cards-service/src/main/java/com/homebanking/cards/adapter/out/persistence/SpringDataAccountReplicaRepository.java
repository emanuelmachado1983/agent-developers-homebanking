package com.homebanking.cards.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface SpringDataAccountReplicaRepository extends JpaRepository<AccountReplicaJpaEntity, String> {

    boolean existsByOwnerIdAndCurrency(UUID ownerId, String currency);
}
