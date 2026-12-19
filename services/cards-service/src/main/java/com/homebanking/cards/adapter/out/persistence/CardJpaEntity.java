package com.homebanking.cards.adapter.out.persistence;

import com.homebanking.cards.domain.Card;
import com.homebanking.cards.domain.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A card. {@code uk_card_owner} is what guarantees one card per user under concurrency (D-016-01);
 * {@code idx_card_next_closing} lets the closing job find the due cards through an index.
 */
@Entity
@Table(name = "card",
        uniqueConstraints = @UniqueConstraint(name = "uk_card_owner", columnNames = "owner_id"),
        indexes = @Index(name = "idx_card_next_closing", columnList = "next_closing_at"))
class CardJpaEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(name = "last4", nullable = false, length = 4)
    private String last4;

    @Column(name = "credit_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal creditLimit;

    @Column(name = "debt", nullable = false, precision = 19, scale = 2)
    private BigDecimal debt;

    @Column(name = "issued_at", nullable = false)
    private Instant issuedAt;

    @Column(name = "statements_closed", nullable = false)
    private int statementsClosed;

    @Column(name = "next_closing_at", nullable = false)
    private Instant nextClosingAt;

    protected CardJpaEntity() {
    }

    static CardJpaEntity from(Card card) {
        CardJpaEntity entity = new CardJpaEntity();
        entity.id = card.id();
        entity.ownerId = card.ownerId();
        entity.last4 = card.last4();
        entity.creditLimit = card.creditLimit().amount();
        entity.issuedAt = card.issuedAt();
        entity.apply(card);
        return entity;
    }

    /** Copies the mutable part of the card. */
    void apply(Card card) {
        this.debt = card.debt().amount();
        this.statementsClosed = card.statementsClosed();
        this.nextClosingAt = card.nextClosingAt();
    }

    Card toDomain() {
        return Card.restore(id, ownerId, last4, Money.ars(creditLimit), Money.ars(debt), issuedAt, statementsClosed,
                nextClosingAt);
    }
}
