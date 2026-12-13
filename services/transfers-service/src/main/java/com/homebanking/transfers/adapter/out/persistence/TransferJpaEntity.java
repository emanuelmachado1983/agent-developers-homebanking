package com.homebanking.transfers.adapter.out.persistence;

import com.homebanking.transfers.domain.AttentionReason;
import com.homebanking.transfers.domain.Currency;
import com.homebanking.transfers.domain.Money;
import com.homebanking.transfers.domain.Transfer;
import com.homebanking.transfers.domain.TransferStatus;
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

/** A transfer saga instance. Mapped to and from the domain {@link Transfer}. */
@Entity
@Table(name = "transfer", indexes = {
        @Index(name = "idx_transfer_source", columnList = "source_account_number"),
        @Index(name = "idx_transfer_destination", columnList = "destination_account_number"),
        @Index(name = "idx_transfer_status_next_timeout", columnList = "status, next_timeout_at")})
class TransferJpaEntity {

    static final int FAILURE_REASON_MAX = 255;

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "source_account_number", nullable = false, length = 255)
    private String sourceAccountNumber;

    @Column(name = "destination_account_number", nullable = false, length = 255)
    private String destinationAccountNumber;

    @Column(name = "requested_by", nullable = false)
    private UUID requestedBy;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "description", length = 140)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TransferStatus status;

    @Column(name = "failure_reason", length = FAILURE_REASON_MAX)
    private String failureReason;

    @Column(name = "reversal_failure_reason", length = FAILURE_REASON_MAX)
    private String reversalFailureReason;

    @Column(name = "compensated", nullable = false)
    private boolean compensated;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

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

    protected TransferJpaEntity() {
    }

    static TransferJpaEntity from(Transfer transfer) {
        TransferJpaEntity entity = new TransferJpaEntity();
        entity.id = transfer.id();
        entity.sourceAccountNumber = transfer.sourceAccountNumber();
        entity.destinationAccountNumber = transfer.destinationAccountNumber();
        entity.requestedBy = transfer.requestedBy();
        entity.amount = transfer.amount().amount();
        entity.currency = transfer.amount().currency().name();
        entity.description = transfer.description();
        entity.createdAt = transfer.createdAt();
        entity.correlationId = transfer.correlationId();
        entity.apply(transfer);
        return entity;
    }

    /** Copies the mutable part of the saga state. */
    void apply(Transfer transfer) {
        this.status = transfer.status();
        // A reason must never make the save fail (a failed credit/reversal step would end in the DLT).
        this.failureReason = bounded(transfer.failureReason());
        this.reversalFailureReason = bounded(transfer.reversalFailureReason());
        this.compensated = transfer.compensated();
        this.updatedAt = transfer.updatedAt();
        this.stepAttempts = transfer.stepAttempts();
        this.nextTimeoutAt = transfer.nextTimeoutAt();
        this.attentionReason = transfer.attentionReason();
    }

    private static String bounded(String reason) {
        return reason != null && reason.length() > FAILURE_REASON_MAX
                ? reason.substring(0, FAILURE_REASON_MAX) : reason;
    }

    Transfer toDomain() {
        return Transfer.restore(id, sourceAccountNumber, destinationAccountNumber, requestedBy,
                Money.of(amount, Currency.valueOf(currency)), description, status, failureReason,
                reversalFailureReason, compensated, createdAt, updatedAt, stepAttempts, nextTimeoutAt,
                attentionReason, correlationId);
    }
}
