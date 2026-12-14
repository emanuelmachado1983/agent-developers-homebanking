package com.homebanking.payments.adapter.out.persistence;

import com.homebanking.payments.domain.AttentionReason;
import com.homebanking.payments.domain.Currency;
import com.homebanking.payments.domain.Money;
import com.homebanking.payments.domain.Payment;
import com.homebanking.payments.domain.PaymentStatus;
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

/** A payment (saga instance). Mapped to and from the domain {@link Payment}. */
@Entity
@Table(name = "payment", indexes = {
        @Index(name = "idx_payment_owner", columnList = "owner_id"),
        @Index(name = "idx_payment_status_next_timeout", columnList = "status, next_timeout_at")})
class PaymentJpaEntity {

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

    @Column(name = "biller_id", nullable = false, length = 40)
    private String billerId;

    @Column(name = "biller_name", nullable = false, length = 60)
    private String billerName;

    @Column(name = "customer_reference", nullable = false, length = 30)
    private String customerReference;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PaymentStatus status;

    @Column(name = "failure_reason", length = FAILURE_REASON_MAX)
    private String failureReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "completed_at")
    private Instant completedAt;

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

    protected PaymentJpaEntity() {
    }

    static PaymentJpaEntity from(Payment payment) {
        PaymentJpaEntity entity = new PaymentJpaEntity();
        entity.id = payment.id();
        entity.ownerId = payment.ownerId();
        entity.accountNumber = payment.accountNumber();
        entity.currency = payment.currency().name();
        entity.billerId = payment.billerId();
        entity.billerName = payment.billerName();
        entity.customerReference = payment.customerReference();
        entity.amount = payment.amount().amount();
        entity.createdAt = payment.createdAt();
        entity.correlationId = payment.correlationId();
        entity.apply(payment);
        return entity;
    }

    /** Copies the mutable part of the saga state. */
    void apply(Payment payment) {
        this.status = payment.status();
        // A reason must never make the save fail (the reply would end in the DLT).
        String reason = payment.failureReason();
        this.failureReason = reason != null && reason.length() > FAILURE_REASON_MAX
                ? reason.substring(0, FAILURE_REASON_MAX) : reason;
        this.completedAt = payment.completedAt();
        this.updatedAt = payment.updatedAt();
        this.stepAttempts = payment.stepAttempts();
        this.nextTimeoutAt = payment.nextTimeoutAt();
        this.attentionReason = payment.attentionReason();
    }

    Payment toDomain() {
        return Payment.restore(id, ownerId, accountNumber, billerId, billerName, customerReference,
                Money.of(amount, Currency.valueOf(currency)), status, failureReason, createdAt, completedAt,
                updatedAt, stepAttempts, nextTimeoutAt, attentionReason, correlationId);
    }
}
