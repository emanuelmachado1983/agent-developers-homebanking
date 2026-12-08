package com.homebanking.accounts.adapter.out.persistence;

import com.homebanking.accounts.domain.EntryType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A ledger entry (insert-only). {@code seq} is the internal, increasing id used to order entries (newest first);
 * {@code entryId} is the public id. The currency is the account's.
 */
@Entity
@Table(name = "ledger_entry",
        uniqueConstraints = @UniqueConstraint(name = "uk_ledger_entry_entry_id", columnNames = "entry_id"),
        indexes = @Index(name = "ix_ledger_entry_account_seq", columnList = "account_number, seq"))
class LedgerEntryJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "seq")
    private Long seq;

    @Column(name = "entry_id", nullable = false)
    private UUID entryId;

    @Column(name = "account_number", nullable = false, length = 10)
    private String accountNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, length = 20)
    private EntryType entryType;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "balance_after", nullable = false, precision = 19, scale = 2)
    private BigDecimal balanceAfter;

    @Column(name = "description", length = 140)
    private String description;

    @Column(name = "reference", length = 64)
    private String reference;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    protected LedgerEntryJpaEntity() {
    }

    LedgerEntryJpaEntity(UUID entryId, String accountNumber, EntryType entryType, BigDecimal amount,
                         BigDecimal balanceAfter, String description, String reference, Instant recordedAt) {
        this.entryId = entryId;
        this.accountNumber = accountNumber;
        this.entryType = entryType;
        this.amount = amount;
        this.balanceAfter = balanceAfter;
        this.description = description;
        this.reference = reference;
        this.recordedAt = recordedAt;
    }

    UUID getEntryId() {
        return entryId;
    }

    String getAccountNumber() {
        return accountNumber;
    }

    EntryType getEntryType() {
        return entryType;
    }

    BigDecimal getAmount() {
        return amount;
    }

    BigDecimal getBalanceAfter() {
        return balanceAfter;
    }

    String getDescription() {
        return description;
    }

    String getReference() {
        return reference;
    }

    Instant getRecordedAt() {
        return recordedAt;
    }
}
