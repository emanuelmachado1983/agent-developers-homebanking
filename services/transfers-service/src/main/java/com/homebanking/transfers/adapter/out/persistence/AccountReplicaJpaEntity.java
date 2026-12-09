package com.homebanking.transfers.adapter.out.persistence;

import com.homebanking.transfers.domain.AccountReplica;
import com.homebanking.transfers.domain.Currency;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.util.UUID;

/** Replica of an account, filled from {@code AccountOpened.v1}. */
@Entity
@Table(name = "account_replica", indexes = @Index(name = "idx_account_replica_owner", columnList = "owner_id"))
class AccountReplicaJpaEntity {

    @Id
    @Column(name = "account_number", nullable = false, length = 255)
    private String accountNumber;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    protected AccountReplicaJpaEntity() {
    }

    static AccountReplicaJpaEntity from(AccountReplica account) {
        AccountReplicaJpaEntity entity = new AccountReplicaJpaEntity();
        entity.accountNumber = account.accountNumber();
        entity.apply(account);
        return entity;
    }

    void apply(AccountReplica account) {
        this.ownerId = account.ownerId();
        this.currency = account.currency().name();
        this.status = account.status();
    }

    AccountReplica toDomain() {
        return new AccountReplica(accountNumber, ownerId, Currency.valueOf(currency), status);
    }
}
