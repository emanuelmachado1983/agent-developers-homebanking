package com.homebanking.movements.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface SpringDataMovementRepository extends JpaRepository<MovementJpaEntity, UUID> {

    boolean existsByAccountNumberAndOwnerId(String accountNumber, UUID ownerId);
}
