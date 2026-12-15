package com.homebanking.loans.domain;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A personal loan and its sagas (docs/EVENTS.md, SPEC-014):
 * <pre>
 * PENDING ── credit rejected ─────────► FAILED
 *    ├─ timeouts exhausted ───────────► REQUIRES_ATTENTION (DISBURSEMENT_TIMEOUT)
 *    └─ credited ─► ACTIVE ── installments collected one at a time, oldest first ──┬─ last PAID ─► PAID_OFF
 *                                                                                  ├─ rejected (not funds) ─► REQUIRES_ATTENTION (INSTALLMENT_REJECTED)
 *                                                                                  └─ timeouts exhausted ───► REQUIRES_ATTENTION (INSTALLMENT_TIMEOUT)
 * </pre>
 * Installment: {@code SCHEDULED → COLLECTING → PAID}; rejected for funds → {@code OVERDUE} (retried after one
 * day-length with a <em>new</em> operationId, which is a new attempt and not a re-send).
 * <p>
 * Each reply method validates the state <em>and</em> the step the reply belongs to (its operationId) and throws
 * {@link InvalidTransitionException}, changing nothing, for anything else. {@code ACTIVE} without an installment in
 * {@code COLLECTING} waits for time, not for a reply: it has no timeout. A timeout re-sends the same command and never
 * decides an outcome (SPEC-008 rules).
 */
public final class Loan {

    private final UUID id;
    private final UUID ownerId;
    private final String accountNumber;
    private final Money principal;
    private final int termMonths;
    private final BigDecimal annualRate;
    private final Money installmentAmount;
    private final Money totalInterest;
    private final Money totalAmount;
    private final Instant createdAt;
    private final String correlationId;
    private final List<Installment> installments;
    private LoanStatus status;
    private String failureReason;
    private Instant disbursedAt;
    private Instant paidOffAt;
    private Instant updatedAt;
    private int stepAttempts;
    private Instant nextTimeoutAt;
    private AttentionReason attentionReason;
    private Instant nextCollectionAt;

    private Loan(UUID id, UUID ownerId, String accountNumber, Money principal, int termMonths, BigDecimal annualRate,
                 Money installmentAmount, Money totalInterest, Money totalAmount, LoanStatus status,
                 String failureReason, Instant createdAt, Instant disbursedAt, Instant paidOffAt, Instant updatedAt,
                 int stepAttempts, Instant nextTimeoutAt, AttentionReason attentionReason, String correlationId,
                 List<Installment> installments) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.ownerId = Objects.requireNonNull(ownerId);
        this.accountNumber = Objects.requireNonNull(accountNumber);
        this.principal = Objects.requireNonNull(principal);
        this.termMonths = termMonths;
        this.annualRate = Objects.requireNonNull(annualRate);
        this.installmentAmount = Objects.requireNonNull(installmentAmount);
        this.totalInterest = Objects.requireNonNull(totalInterest);
        this.totalAmount = Objects.requireNonNull(totalAmount);
        this.status = Objects.requireNonNull(status);
        this.failureReason = failureReason;
        this.createdAt = Objects.requireNonNull(createdAt);
        this.disbursedAt = disbursedAt;
        this.paidOffAt = paidOffAt;
        this.updatedAt = Objects.requireNonNull(updatedAt);
        this.stepAttempts = stepAttempts;
        this.nextTimeoutAt = nextTimeoutAt;
        this.attentionReason = attentionReason;
        this.correlationId = correlationId;
        this.installments = new ArrayList<>(installments);
        refreshNextCollection();
    }

    /**
     * A new loan in {@code PENDING}; {@link #disbursementCommand()} is the command to send. The rate and the schedule
     * are frozen here and never recomputed. {@code correlationId} is the one of the request that created it: the
     * commands sent later keep it.
     */
    public static Loan start(UUID id, UUID ownerId, String accountNumber, Money principal, int termMonths,
                             BigDecimal annualRate, AmortizationSchedule schedule, Instant now, TimeoutPolicy policy,
                             String correlationId) {
        List<Installment> rows = schedule.rows().stream().map(Installment::scheduled).toList();
        return new Loan(id, ownerId, accountNumber, principal, termMonths, annualRate, schedule.installmentAmount(),
                schedule.totalInterest(), schedule.totalAmount(), LoanStatus.PENDING, null, now, null, null, now, 1,
                now.plus(policy.timeout(1)), null, correlationId, rows);
    }

    /** Rebuilds a stored loan (persistence adapter). */
    public static Loan restore(UUID id, UUID ownerId, String accountNumber, Money principal, int termMonths,
                               BigDecimal annualRate, Money installmentAmount, Money totalInterest, Money totalAmount,
                               LoanStatus status, String failureReason, Instant createdAt, Instant disbursedAt,
                               Instant paidOffAt, Instant updatedAt, int stepAttempts, Instant nextTimeoutAt,
                               AttentionReason attentionReason, String correlationId, List<Installment> installments) {
        return new Loan(id, ownerId, accountNumber, principal, termMonths, annualRate, installmentAmount,
                totalInterest, totalAmount, status, failureReason, createdAt, disbursedAt, paidOffAt, updatedAt,
                stepAttempts, nextTimeoutAt, attentionReason, correlationId, installments);
    }

    // ---- deterministic operationIds: a retried command is recognised by accounts-service ----

    public static UUID disbursementOperationId(UUID loanId) {
        return operationId(loanId + ":disbursement");
    }

    /** Each attempt of an installment has its own operationId; a timeout re-send keeps the one of its attempt. */
    public static UUID installmentOperationId(UUID loanId, int installmentNumber, int attempt) {
        return operationId(loanId + ":installment:" + installmentNumber + ":attempt:" + attempt);
    }

    private static UUID operationId(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
    }

    // ---- commands ----

    public LoanAction.SendCredit disbursementCommand() {
        return new LoanAction.SendCredit(disbursementOperationId(id), id, accountNumber, principal,
                EntryType.LOAN_DISBURSEMENT, "Loan disbursement");
    }

    private LoanAction.SendDebit installmentCommand(Installment installment) {
        return new LoanAction.SendDebit(installmentOperationId(id, installment.number(), installment.attempts()), id,
                accountNumber, ownerId, installment.amount(), EntryType.LOAN_INSTALLMENT,
                "Loan installment " + installment.number() + "/" + termMonths);
    }

    // ---- disbursement ----

    /** {@code AccountCredited} of the disbursement: PENDING → ACTIVE; every installment gets its {@code dueAt}. */
    public void onCredited(UUID operationId, Instant now, DayLength dayLength) {
        requireDisbursementReply(operationId, "AccountCredited");
        status = LoanStatus.ACTIVE;
        disbursedAt = now;
        for (Installment installment : installments) {
            installment.setDueAt(dayLength.afterMonths(now, installment.number()));
        }
        updatedAt = now;
        stepAttempts = 0;
        nextTimeoutAt = null; // ACTIVE waits for time, not for a reply
        refreshNextCollection();
    }

    /** {@code AccountCreditRejected} of the disbursement: PENDING → FAILED (nothing was credited). */
    public void onCreditRejected(UUID operationId, String reason, Instant now) {
        requireDisbursementReply(operationId, "AccountCreditRejected");
        failureReason = reason;
        finish(LoanStatus.FAILED, now);
    }

    private void requireDisbursementReply(UUID operationId, String reply) {
        if (status != LoanStatus.PENDING || !disbursementOperationId(id).equals(operationId)) {
            throw new InvalidTransitionException(reply + " does not fit the loan (status " + status + ")");
        }
    }

    // ---- collection ----

    /**
     * Collection job: only the <em>oldest unpaid</em> installment of an {@code ACTIVE} loan may be attempted, and only
     * when it is {@code SCHEDULED} with {@code dueAt <= now} or {@code OVERDUE} with {@code nextAttemptAt <= now}.
     * Then it becomes {@code COLLECTING} with a new attempt, {@code stepAttempts = 1}, and the debit command to send.
     * Empty (and nothing changes) in any other case.
     */
    public Optional<LoanAction> onCollectionDue(Instant now, TimeoutPolicy policy) {
        if (status != LoanStatus.ACTIVE) {
            return Optional.empty();
        }
        Optional<Installment> oldest = oldestUnpaid();
        if (oldest.isEmpty()) {
            return Optional.empty();
        }
        Installment installment = oldest.get();
        boolean due = switch (installment.status()) {
            case SCHEDULED -> installment.dueAt() != null && !installment.dueAt().isAfter(now);
            case OVERDUE -> installment.nextAttemptAt() != null && !installment.nextAttemptAt().isAfter(now);
            case COLLECTING, PAID -> false;
        };
        if (!due) {
            return Optional.empty();
        }
        installment.startAttempt();
        updatedAt = now;
        stepAttempts = 1;
        nextTimeoutAt = now.plus(policy.timeout(1));
        refreshNextCollection();
        return Optional.of(installmentCommand(installment));
    }

    /** {@code AccountDebited} of the current attempt: the installment is {@code PAID}; the last one → PAID_OFF. */
    public void onDebited(UUID operationId, Instant now) {
        Installment installment = requireInstallmentReply(operationId, "AccountDebited");
        installment.markPaid(now);
        updatedAt = now;
        stepAttempts = 0;
        nextTimeoutAt = null;
        if (installments.stream().allMatch(Installment::isPaid)) {
            paidOffAt = now;
            finish(LoanStatus.PAID_OFF, now);
        }
        refreshNextCollection();
    }

    /**
     * {@code AccountDebitRejected} of the current attempt. {@code INSUFFICIENT_FUNDS}: the installment is
     * {@code OVERDUE} with {@code nextAttemptAt = now + 1 x day-length} (empty result). Any other reason: the loan is
     * {@code REQUIRES_ATTENTION} ({@code INSTALLMENT_REJECTED}) and a {@link LoanAction.RequireAttention} is returned.
     */
    public Optional<LoanAction> onDebitRejected(UUID operationId, String reason, Instant now, DayLength dayLength) {
        Installment installment = requireInstallmentReply(operationId, "AccountDebitRejected");
        if (INSUFFICIENT_FUNDS.equals(reason)) {
            installment.markOverdue(reason, dayLength.afterOneDay(now));
            updatedAt = now;
            stepAttempts = 0;
            nextTimeoutAt = null;
            refreshNextCollection();
            return Optional.empty();
        }
        attentionReason = AttentionReason.INSTALLMENT_REJECTED;
        finish(LoanStatus.REQUIRES_ATTENTION, now);
        return Optional.of(new LoanAction.RequireAttention(id, installment.number(), reason));
    }

    private static final String INSUFFICIENT_FUNDS = "INSUFFICIENT_FUNDS";

    private Installment requireInstallmentReply(UUID operationId, String reply) {
        if (status == LoanStatus.ACTIVE) {
            Optional<Installment> collecting = collecting();
            if (collecting.isPresent()
                    && installmentCommand(collecting.get()).operationId().equals(operationId)) {
                return collecting.get();
            }
        }
        throw new InvalidTransitionException(reply + " does not fit the loan (status " + status + ")");
    }

    // ---- timeout (SPEC-008 rules) ----

    /**
     * The reply of the current step did not arrive in time. Only in {@code PENDING}, or in {@code ACTIVE} with an
     * installment in {@code COLLECTING}, with {@code nextTimeoutAt <= now}; anywhere else it is a no-op (empty).
     * <ul>
     *     <li>attempts left: the <em>same</em> command (same operationId) is returned to be sent again and the next
     *     deadline is {@code now + timeout(stepAttempts)} (evaluated with the count after the increment);</li>
     *     <li>no attempts left: {@code REQUIRES_ATTENTION} with {@code DISBURSEMENT_TIMEOUT} /
     *     {@code INSTALLMENT_TIMEOUT}; the result is a {@link LoanAction.GaveUp} (nothing is sent).</li>
     * </ul>
     */
    public Optional<LoanAction> onTimeout(Instant now, TimeoutPolicy policy) {
        if (nextTimeoutAt == null || nextTimeoutAt.isAfter(now)) {
            return Optional.empty();
        }
        Optional<Installment> collecting = collecting();
        boolean waitingDisbursement = status == LoanStatus.PENDING;
        boolean waitingInstallment = status == LoanStatus.ACTIVE && collecting.isPresent();
        if (!waitingDisbursement && !waitingInstallment) {
            return Optional.empty();
        }
        if (stepAttempts < policy.maxAttempts()) {
            stepAttempts++;
            nextTimeoutAt = now.plus(policy.timeout(stepAttempts));
            updatedAt = now;
            return Optional.of(waitingDisbursement ? disbursementCommand() : installmentCommand(collecting.get()));
        }
        LoanStatus waitingIn = status;
        int number = waitingInstallment ? collecting.get().number() : 0;
        attentionReason = waitingDisbursement ? AttentionReason.DISBURSEMENT_TIMEOUT
                : AttentionReason.INSTALLMENT_TIMEOUT;
        finish(LoanStatus.REQUIRES_ATTENTION, now);
        return Optional.of(new LoanAction.GaveUp(id, waitingIn, number, attentionReason));
    }

    // ---- internals ----

    private Optional<Installment> collecting() {
        return installments.stream().filter(i -> i.status() == InstallmentStatus.COLLECTING).findFirst();
    }

    /** The oldest installment that is not {@code PAID}. */
    private Optional<Installment> oldestUnpaid() {
        return installments.stream().filter(i -> !i.isPaid()).findFirst();
    }

    /** Enters a final state: nothing is awaited or collected any more. */
    private void finish(LoanStatus next, Instant now) {
        status = next;
        updatedAt = now;
        stepAttempts = 0;
        nextTimeoutAt = null;
        refreshNextCollection();
    }

    /** When the oldest unpaid installment may be attempted (only for an ACTIVE loan; null while one is collecting). */
    private void refreshNextCollection() {
        nextCollectionAt = null;
        if (status != LoanStatus.ACTIVE) {
            return;
        }
        oldestUnpaid().ifPresent(installment -> {
            nextCollectionAt = switch (installment.status()) {
                case SCHEDULED -> installment.dueAt();
                case OVERDUE -> installment.nextAttemptAt();
                case COLLECTING, PAID -> null;
            };
        });
    }

    // ---- derived values for the REST body ----

    /** Count of {@code PAID} installments. */
    public int paidInstallments() {
        return (int) installments.stream().filter(Installment::isPaid).count();
    }

    /** Principal minus the principal of the paid installments: the {@code balanceAfter} of the last paid one. */
    public Money outstandingPrincipal() {
        Money outstanding = principal;
        for (Installment installment : installments) {
            if (installment.isPaid()) {
                outstanding = installment.balanceAfter();
            }
        }
        return outstanding;
    }

    /** The oldest unpaid installment, or empty when all are paid. */
    public Optional<Installment> nextInstallment() {
        return oldestUnpaid();
    }

    // ---- getters ----

    public UUID id() {
        return id;
    }

    public UUID ownerId() {
        return ownerId;
    }

    public String accountNumber() {
        return accountNumber;
    }

    /** Always ARS (D-014-01). */
    public Currency currency() {
        return principal.currency();
    }

    public Money principal() {
        return principal;
    }

    public int termMonths() {
        return termMonths;
    }

    /** TNA in percent, scale 2, frozen at creation. */
    public BigDecimal annualRate() {
        return annualRate;
    }

    public Money installmentAmount() {
        return installmentAmount;
    }

    public Money totalInterest() {
        return totalInterest;
    }

    public Money totalAmount() {
        return totalAmount;
    }

    public LoanStatus status() {
        return status;
    }

    public String failureReason() {
        return failureReason;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant disbursedAt() {
        return disbursedAt;
    }

    public Instant paidOffAt() {
        return paidOffAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    /** The schedule, ordered by number. */
    public List<Installment> installments() {
        return List.copyOf(installments);
    }

    /** How many times the command of the current step has been sent (internal). */
    public int stepAttempts() {
        return stepAttempts;
    }

    /** When the current step times out; {@code null} when no reply is awaited (internal). */
    public Instant nextTimeoutAt() {
        return nextTimeoutAt;
    }

    /** Why the loan is in {@code REQUIRES_ATTENTION}; {@code null} otherwise (internal). */
    public AttentionReason attentionReason() {
        return attentionReason;
    }

    /**
     * When the collection job may attempt the oldest unpaid installment (internal, derived; used by the index of the
     * job). {@code null} unless the loan is {@code ACTIVE} and the oldest unpaid installment waits for time.
     */
    public Instant nextCollectionAt() {
        return nextCollectionAt;
    }

    /** Correlation id of the request that created the loan (internal); may be {@code null}. */
    public String correlationId() {
        return correlationId;
    }
}
