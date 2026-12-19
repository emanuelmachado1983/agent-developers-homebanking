package com.homebanking.cards.adapter.out.persistence;

import com.homebanking.cards.domain.AttentionReason;
import com.homebanking.cards.domain.CardPayment;
import com.homebanking.cards.domain.CardPaymentStatus;
import com.homebanking.cards.domain.Money;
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

/** A card payment (saga instance). Mapped to and from the domain {@link CardPayment}. */
@Entity
@Table(name = "card_payment", indexes = {
        @Index(name = "idx_card_payment_card_created", columnList = "card_id, created_at"),
        @Index(name = "idx_card_payment_card_status", columnList = "card_id, status"),
        @Index(name = "idx_card_payment_status_next_timeout", columnList = "status, next_timeout_at")})
class CardPaymentJpaEntity {

    static final int FAILURE_REASON_MAX = 255;

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "card_id", nullable = false)
    private UUID cardId;

    @Column(name = "card_last4", nullable = false, length = 4)
    private String cardLast4;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(name = "account_number", nullable = false, length = 255)
    private String accountNumber;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private CardPaymentStatus status;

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

    protected CardPaymentJpaEntity() {
    }

    static CardPaymentJpaEntity from(CardPayment payment) {
        CardPaymentJpaEntity entity = new CardPaymentJpaEntity();
        entity.id = payment.id();
        entity.cardId = payment.cardId();
        entity.cardLast4 = payment.cardLast4();
        entity.ownerId = payment.ownerId();
        entity.accountNumber = payment.accountNumber();
        entity.amount = payment.amount().amount();
        entity.createdAt = payment.createdAt();
        entity.correlationId = payment.correlationId();
        entity.apply(payment);
        return entity;
    }

    /** Copies the mutable part of the saga state. */
    void apply(CardPayment payment) {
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

    CardPayment toDomain() {
        return CardPayment.restore(id, cardId, cardLast4, ownerId, accountNumber, Money.ars(amount), status,
                failureReason, createdAt, completedAt, updatedAt, stepAttempts, nextTimeoutAt, attentionReason,
                correlationId);
    }
}
