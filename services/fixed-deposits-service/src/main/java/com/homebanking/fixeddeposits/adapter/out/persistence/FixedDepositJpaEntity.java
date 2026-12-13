package com.homebanking.fixeddeposits.adapter.out.persistence;

import com.homebanking.fixeddeposits.domain.AttentionReason;
import com.homebanking.fixeddeposits.domain.Currency;
import com.homebanking.fixeddeposits.domain.FixedDeposit;
import com.homebanking.fixeddeposits.domain.FixedDepositStatus;
import com.homebanking.fixeddeposits.domain.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A fixed deposit (saga instance). Mapped to and from the domain {@link FixedDeposit}. */
@Entity
@Table(name = "fixed_deposit", indexes = {
        @Index(name = "idx_fixed_deposit_owner", columnList = "owner_id"),
        @Index(name = "idx_fixed_deposit_status_matures", columnList = "status, matures_at"),
        @Index(name = "idx_fixed_deposit_status_next_timeout", columnList = "status, next_timeout_at")})
class FixedDepositJpaEntity {

    static final int FAILURE_REASON_MAX = 255;

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(name = "account_number", nullable = false, length = 255)
    private String accountNumber;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "principal", nullable = false, precision = 19, scale = 2)
    private BigDecimal principal;

    @Column(name = "term_days", nullable = false)
    private int termDays;

    @Column(name = "annual_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal annualRate;

    @Column(name = "interest", nullable = false, precision = 19, scale = 2)
    private BigDecimal interest;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private FixedDepositStatus status;

    @Column(name = "failure_reason", length = FAILURE_REASON_MAX)
    private String failureReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "constituted_at")
    private Instant constitutedAt;

    @Column(name = "matures_at")
    private Instant maturesAt;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "step_attempts", nullable = false)
    private int stepAttempts;

    @Column(name = "next_timeout_at")
    private Instant nextTimeoutAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "attention_reason", length = 30)
    private AttentionReason attentionReason;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    protected FixedDepositJpaEntity() {
    }

    static FixedDepositJpaEntity from(FixedDeposit deposit) {
        FixedDepositJpaEntity entity = new FixedDepositJpaEntity();
        entity.id = deposit.id();
        entity.ownerId = deposit.ownerId();
        entity.accountNumber = deposit.accountNumber();
        entity.currency = deposit.currency().name();
        entity.principal = deposit.principal().amount();
        entity.termDays = deposit.termDays();
        entity.annualRate = deposit.annualRate();
        entity.interest = deposit.interest().amount();
        entity.createdAt = deposit.createdAt();
        entity.correlationId = deposit.correlationId();
        entity.apply(deposit);
        return entity;
    }

    /** Copies the mutable part of the saga state. */
    void apply(FixedDeposit deposit) {
        this.status = deposit.status();
        // A reason must never make the save fail (the reply would end in the DLT).
        String reason = deposit.failureReason();
        this.failureReason = reason != null && reason.length() > FAILURE_REASON_MAX
                ? reason.substring(0, FAILURE_REASON_MAX) : reason;
        this.constitutedAt = deposit.constitutedAt();
        this.maturesAt = deposit.maturesAt();
        this.paidAt = deposit.paidAt();
        this.updatedAt = deposit.updatedAt();
        this.stepAttempts = deposit.stepAttempts();
        this.nextTimeoutAt = deposit.nextTimeoutAt();
        this.attentionReason = deposit.attentionReason();
    }

    FixedDeposit toDomain() {
        Currency c = Currency.valueOf(currency);
        return FixedDeposit.restore(id, ownerId, accountNumber, Money.of(principal, c), termDays, annualRate,
                Money.of(interest, c), status, failureReason, createdAt, constitutedAt, maturesAt, paidAt, updatedAt,
                stepAttempts, nextTimeoutAt, attentionReason, correlationId);
    }
}
