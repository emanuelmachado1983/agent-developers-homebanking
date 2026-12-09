package com.homebanking.accounts.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import com.homebanking.accounts.domain.AccountStatus;
import com.homebanking.accounts.domain.AccountType;
import com.homebanking.accounts.domain.Currency;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "account", uniqueConstraints = {
        @UniqueConstraint(name = AccountJpaEntity.UK_ACCOUNT_NUMBER, columnNames = "account_number"),
        @UniqueConstraint(name = AccountJpaEntity.UK_OWNER_TYPE_CURRENCY,
                columnNames = {"owner_id", "type", "currency"})})
class AccountJpaEntity {

    static final String UK_ACCOUNT_NUMBER = "uk_account_number";
    static final String UK_OWNER_TYPE_CURRENCY = "uk_account_owner_type_currency";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_number", nullable = false, length = 10)
    private String accountNumber;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20)
    private AccountType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "currency", nullable = false, length = 3)
    private Currency currency;

    @Column(name = "balance", nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private AccountStatus status;

    @Column(name = "opened_at", nullable = false)
    private Instant openedAt;

    protected AccountJpaEntity() {
    }

    AccountJpaEntity(String accountNumber, UUID ownerId, AccountType type, Currency currency, BigDecimal balance,
                     AccountStatus status, Instant openedAt) {
        this.accountNumber = accountNumber;
        this.ownerId = ownerId;
        this.type = type;
        this.currency = currency;
        this.balance = balance;
        this.status = status;
        this.openedAt = openedAt;
    }

    Long getId() {
        return id;
    }

    String getAccountNumber() {
        return accountNumber;
    }

    UUID getOwnerId() {
        return ownerId;
    }

    AccountType getType() {
        return type;
    }

    Currency getCurrency() {
        return currency;
    }

    BigDecimal getBalance() {
        return balance;
    }

    void setBalance(BigDecimal balance) {
        this.balance = balance;
    }

    AccountStatus getStatus() {
        return status;
    }

    Instant getOpenedAt() {
        return openedAt;
    }
}
