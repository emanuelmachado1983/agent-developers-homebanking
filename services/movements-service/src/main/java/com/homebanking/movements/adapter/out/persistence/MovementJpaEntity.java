package com.homebanking.movements.adapter.out.persistence;

import com.homebanking.movements.domain.Currency;
import com.homebanking.movements.domain.EntryType;
import com.homebanking.movements.domain.Money;
import com.homebanking.movements.domain.Movement;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One ledger entry of accounts-service, from {@code LedgerEntryRecorded.v1}. */
@Entity
@Table(name = "movement", indexes = {
        @Index(name = "idx_movement_owner_recorded", columnList = "owner_id, recorded_at"),
        @Index(name = "idx_movement_account_recorded", columnList = "account_number, recorded_at")})
class MovementJpaEntity {

    @Id
    @Column(name = "entry_id", nullable = false)
    private UUID entryId;

    @Column(name = "account_number", nullable = false, length = 255)
    private String accountNumber;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(name = "entry_type", nullable = false, length = 20)
    private String entryType;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "balance_after", nullable = false, precision = 19, scale = 2)
    private BigDecimal balanceAfter;

    @Column(name = "description", length = 500)
    private String description;

    @Column(name = "reference", length = 255)
    private String reference;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    protected MovementJpaEntity() {
    }

    static MovementJpaEntity from(Movement movement) {
        MovementJpaEntity entity = new MovementJpaEntity();
        entity.entryId = movement.entryId();
        entity.accountNumber = movement.accountNumber();
        entity.ownerId = movement.ownerId();
        entity.entryType = movement.entryType().name();
        entity.currency = movement.amount().currency().name();
        entity.amount = movement.amount().amount();
        entity.balanceAfter = movement.balanceAfter().amount();
        entity.description = movement.description();
        entity.reference = movement.reference();
        entity.recordedAt = movement.recordedAt();
        return entity;
    }

    Movement toDomain() {
        Currency c = Currency.valueOf(currency);
        return new Movement(entryId, accountNumber, ownerId, EntryType.valueOf(entryType), Money.of(amount, c),
                Money.of(balanceAfter, c), description, reference, recordedAt);
    }
}
