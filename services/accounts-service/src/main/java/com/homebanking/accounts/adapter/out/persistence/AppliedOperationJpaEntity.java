package com.homebanking.accounts.adapter.out.persistence;

import com.homebanking.accounts.domain.OperationOutcome;
import com.homebanking.accounts.domain.RejectionReason;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * The outcome of a debit/credit command by {@code operationId} (primary key: the same operationId can never be stored
 * twice), with everything needed to send exactly the same reply again.
 */
@Entity
@Table(name = "applied_operation")
class AppliedOperationJpaEntity {

    @Id
    @Column(name = "operation_id", nullable = false)
    private UUID operationId;

    @Column(name = "saga_id", nullable = false)
    private UUID sagaId;

    @Column(name = "account_number", nullable = false, length = 255)
    private String accountNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 20)
    private OperationOutcome.Kind kind;

    @Column(name = "amount", precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "balance_after", precision = 19, scale = 2)
    private BigDecimal balanceAfter;

    @Column(name = "currency", length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason", length = 30)
    private RejectionReason reason;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    protected AppliedOperationJpaEntity() {
    }

    AppliedOperationJpaEntity(UUID operationId, UUID sagaId, String accountNumber, OperationOutcome.Kind kind,
                              BigDecimal amount, BigDecimal balanceAfter, String currency, RejectionReason reason,
                              Instant recordedAt) {
        this.operationId = operationId;
        this.sagaId = sagaId;
        this.accountNumber = accountNumber;
        this.kind = kind;
        this.amount = amount;
        this.balanceAfter = balanceAfter;
        this.currency = currency;
        this.reason = reason;
        this.recordedAt = recordedAt;
    }

    UUID getOperationId() {
        return operationId;
    }

    UUID getSagaId() {
        return sagaId;
    }

    String getAccountNumber() {
        return accountNumber;
    }

    OperationOutcome.Kind getKind() {
        return kind;
    }

    BigDecimal getAmount() {
        return amount;
    }

    BigDecimal getBalanceAfter() {
        return balanceAfter;
    }

    String getCurrency() {
        return currency;
    }

    RejectionReason getReason() {
        return reason;
    }
}
