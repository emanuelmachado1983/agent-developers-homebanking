package com.homebanking.accounts.adapter.out.persistence;

import com.homebanking.accounts.domain.AccountType;
import com.homebanking.accounts.domain.Currency;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface SpringDataAccountRepository extends JpaRepository<AccountJpaEntity, Long> {

    Optional<AccountJpaEntity> findByAccountNumber(String accountNumber);

    /** {@code select ... for update}: the row stays locked until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AccountJpaEntity a where a.accountNumber = :accountNumber")
    Optional<AccountJpaEntity> findByAccountNumberForUpdate(@Param("accountNumber") String accountNumber);

    List<AccountJpaEntity> findByOwnerIdOrderByOpenedAtAscIdAsc(UUID ownerId);

    boolean existsByOwnerIdAndTypeAndCurrency(UUID ownerId, AccountType type, Currency currency);

    boolean existsByAccountNumber(String accountNumber);
}
