package com.homebanking.cards.adapter.out.persistence;

import com.homebanking.cards.domain.Money;
import com.homebanking.cards.domain.Statement;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A closed statement (frozen: inserted once, never updated). Unique per card and number. */
@Entity
@Table(name = "statement",
        uniqueConstraints = @UniqueConstraint(name = "uk_statement_card_number", columnNames = {"card_id", "number"}))
class StatementJpaEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "card_id", nullable = false)
    private UUID cardId;

    @Column(name = "number", nullable = false)
    private int number;

    @Column(name = "period_start", nullable = false)
    private Instant periodStart;

    @Column(name = "closing_at", nullable = false)
    private Instant closingAt;

    @Column(name = "due_at", nullable = false)
    private Instant dueAt;

    @Column(name = "previous_balance", nullable = false, precision = 19, scale = 2)
    private BigDecimal previousBalance;

    @Column(name = "payments", nullable = false, precision = 19, scale = 2)
    private BigDecimal payments;

    @Column(name = "interest", nullable = false, precision = 19, scale = 2)
    private BigDecimal interest;

    @Column(name = "charges", nullable = false, precision = 19, scale = 2)
    private BigDecimal charges;

    @Column(name = "total_balance", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalBalance;

    @Column(name = "minimum_payment", nullable = false, precision = 19, scale = 2)
    private BigDecimal minimumPayment;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "statement_line", joinColumns = @JoinColumn(name = "statement_id"))
    @OrderColumn(name = "line_order")
    private List<StatementLineEmbeddable> lines = new ArrayList<>();

    protected StatementJpaEntity() {
    }

    static StatementJpaEntity from(Statement s) {
        StatementJpaEntity e = new StatementJpaEntity();
        e.id = UUID.randomUUID();
        e.cardId = s.cardId();
        e.number = s.number();
        e.periodStart = s.periodStart();
        e.closingAt = s.closingAt();
        e.dueAt = s.dueAt();
        e.previousBalance = s.previousBalance().amount();
        e.payments = s.payments().amount();
        e.interest = s.interest().amount();
        e.charges = s.charges().amount();
        e.totalBalance = s.totalBalance().amount();
        e.minimumPayment = s.minimumPayment().amount();
        s.lines().forEach(line -> e.lines.add(StatementLineEmbeddable.from(line)));
        return e;
    }

    /** With the lines (needs an open session: the collection is lazy). */
    Statement toDomain() {
        return toDomain(true);
    }

    /** Without the lines (the list of statements does not show them). */
    Statement toDomainWithoutLines() {
        return toDomain(false);
    }

    private Statement toDomain(boolean withLines) {
        return Statement.restore(cardId, number, periodStart, closingAt, dueAt, Money.ars(previousBalance),
                Money.ars(payments), Money.ars(interest), Money.ars(charges), Money.ars(totalBalance),
                Money.ars(minimumPayment),
                withLines ? lines.stream().map(StatementLineEmbeddable::toDomain).toList() : List.of());
    }
}
