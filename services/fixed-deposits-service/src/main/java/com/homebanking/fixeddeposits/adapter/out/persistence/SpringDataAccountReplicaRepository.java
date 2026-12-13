package com.homebanking.fixeddeposits.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

interface SpringDataAccountReplicaRepository extends JpaRepository<AccountReplicaJpaEntity, String> {
}
