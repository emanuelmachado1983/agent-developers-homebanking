package com.homebanking.loans.adapter.out.persistence;

import com.homebanking.loans.domain.AttentionReason;
import com.homebanking.loans.domain.Currency;
import com.homebanking.loans.domain.Installment;
import com.homebanking.loans.domain.Loan;
import com.homebanking.loans.domain.LoanStatus;
import com.homebanking.loans.domain.Money;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * A loan (saga instance) with its schedule. Mapped to and from the domain {@link Loan}.
 * <p>
 * {@code active_owner_id} holds the owner while the loan is {@code PENDING}, {@code ACTIVE} or
 * {@code REQUIRES_ATTENTION} and is {@code null} otherwise; its unique constraint is what guarantees one active loan
 * per user under concurrency (D-014-04). {@code next_collection_at} lets the collection job find the due loans through
 * an index.
 */
@Entity
@Table(name = "loan",
        uniqueConstraints = @UniqueConstraint(name = "uk_loan_active_owner", columnNames = "active_owner_id"),
        indexes = {
                @Index(name = "idx_loan_owner_created", columnList = "owner_id, created_at"),
                @Index(name = "idx_loan_status_next_collection", columnList = "status, next_collection_at"),
                @Index(name = "idx_loan_next_timeout", columnList = "next_timeout_at")})
class LoanJpaEntity {

    static final int FAILURE_REASON_MAX = 255;

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(name = "active_owner_id")
    private UUID activeOwnerId;

    @Column(name = "account_number", nullable = false, length = 255)
    private String accountNumber;

    @Column(name = "principal", nullable = false, precision = 19, scale = 2)
    private BigDecimal principal;

    @Column(name = "term_months", nullable = false)
    private int termMonths;

    @Column(name = "annual_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal annualRate;

    @Column(name = "installment_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal installmentAmount;

    @Column(name = "total_interest", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalInterest;

    @Column(name = "total_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal totalAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private LoanStatus status;

    @Column(name = "failure_reason", length = FAILURE_REASON_MAX)
    private String failureReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "disbursed_at")
    private Instant disbursedAt;

    @Column(name = "paid_off_at")
    private Instant paidOffAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "step_attempts", nullable = false)
    private int stepAttempts;

    @Column(name = "next_timeout_at")
    private Instant nextTimeoutAt;

    @Column(name = "next_collection_at")
    private Instant nextCollectionAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "attention_reason", length = 30)
    private AttentionReason attentionReason;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "loan_installment", joinColumns = @JoinColumn(name = "loan_id"))
    @MapKeyColumn(name = "number")
    private Map<Integer, InstallmentEmbeddable> installments = new TreeMap<>();

    protected LoanJpaEntity() {
    }

    static LoanJpaEntity from(Loan loan) {
        LoanJpaEntity entity = new LoanJpaEntity();
        entity.id = loan.id();
        entity.ownerId = loan.ownerId();
        entity.accountNumber = loan.accountNumber();
        entity.principal = loan.principal().amount();
        entity.termMonths = loan.termMonths();
        entity.annualRate = loan.annualRate();
        entity.installmentAmount = loan.installmentAmount().amount();
        entity.totalInterest = loan.totalInterest().amount();
        entity.totalAmount = loan.totalAmount().amount();
        entity.createdAt = loan.createdAt();
        entity.correlationId = loan.correlationId();
        entity.apply(loan);
        return entity;
    }

    /** Copies the mutable part of the saga state (including the collection state of every installment). */
    void apply(Loan loan) {
        this.status = loan.status();
        this.activeOwnerId = loan.status().blocksNewLoans() ? loan.ownerId() : null;
        // A reason must never make the save fail (the reply would end in the DLT).
        String reason = loan.failureReason();
        this.failureReason = reason != null && reason.length() > FAILURE_REASON_MAX
                ? reason.substring(0, FAILURE_REASON_MAX) : reason;
        this.disbursedAt = loan.disbursedAt();
        this.paidOffAt = loan.paidOffAt();
        this.updatedAt = loan.updatedAt();
        this.stepAttempts = loan.stepAttempts();
        this.nextTimeoutAt = loan.nextTimeoutAt();
        this.nextCollectionAt = loan.nextCollectionAt();
        this.attentionReason = loan.attentionReason();
        for (Installment installment : loan.installments()) {
            this.installments.put(installment.number(), InstallmentEmbeddable.from(installment));
        }
    }

    Loan toDomain() {
        Currency c = Currency.ARS;
        List<Installment> rows = new ArrayList<>();
        installments.entrySet().stream().sorted(Map.Entry.comparingByKey(Comparator.naturalOrder()))
                .forEach(e -> rows.add(e.getValue().toDomain(e.getKey())));
        return Loan.restore(id, ownerId, accountNumber, Money.of(principal, c), termMonths, annualRate,
                Money.of(installmentAmount, c), Money.of(totalInterest, c), Money.of(totalAmount, c), status,
                failureReason, createdAt, disbursedAt, paidOffAt, updatedAt, stepAttempts, nextTimeoutAt,
                attentionReason, correlationId, rows);
    }
}
