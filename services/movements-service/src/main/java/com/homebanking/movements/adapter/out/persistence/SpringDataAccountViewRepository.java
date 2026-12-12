package com.homebanking.movements.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

interface SpringDataAccountViewRepository extends JpaRepository<AccountViewJpaEntity, AccountViewId> {

    @Query("select a from AccountViewJpaEntity a where a.id.ownerId = :ownerId and a.id.accountNumber in :numbers")
    List<AccountViewJpaEntity> findByOwnerAndNumbers(@Param("ownerId") UUID ownerId,
                                                     @Param("numbers") Collection<String> numbers);
}
