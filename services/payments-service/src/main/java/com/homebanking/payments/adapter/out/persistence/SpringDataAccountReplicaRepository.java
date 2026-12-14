package com.homebanking.payments.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

interface SpringDataAccountReplicaRepository extends JpaRepository<AccountReplicaJpaEntity, String> {
}
