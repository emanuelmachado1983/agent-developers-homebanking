package com.homebanking.fixeddeposits.domain;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A fixed deposit and its two sagas (docs/EVENTS.md, SPEC-010):
 * <pre>
 * PENDING ── debit rejected ───────────► FAILED
 *    ├─ timeouts exhausted ────────────► REQUIRES_ATTENTION (DEBIT_TIMEOUT)
 *    └─ debited ─► ACTIVE ── maturity (maturesAt &lt;= now) ─► MATURING ── credited ───────► PAID
 *                                                              ├─ credit rejected ─────────► REQUIRES_ATTENTION (PAYOUT_REJECTED)
 *                                                              └─ timeouts exhausted ──────► REQUIRES_ATTENTION (PAYOUT_TIMEOUT)
 * </pre>
 * Each reply method validates the state <em>and</em> the step the reply belongs to (its operationId) and throws
 * {@link InvalidTransitionException}, changing nothing, for anything else. {@code ACTIVE} waits for time, not for a
 * reply: it has no timeout. A timeout re-sends the same command and never decides an outcome (SPEC-008 rules).
 */
public final class FixedDeposit {

    private final UUID id;
    private final UUID ownerId;
    private final String accountNumber;
    private final Money principal;
    private final int termDays;
    private final BigDecimal annualRate;
    private final Money interest;
    private final Instant createdAt;
    private final String correlationId;
    private FixedDepositStatus status;
    private String failureReason;
    private Instant constitutedAt;
    private Instant maturesAt;
    private Instant paidAt;
    private Instant updatedAt;
    private int stepAttempts;
    private Instant nextTimeoutAt;
    private AttentionReason attentionReason;

    private FixedDeposit(UUID id, UUID ownerId, String accountNumber, Money principal, int termDays,
                         BigDecimal annualRate, Money interest, FixedDepositStatus status, String failureReason,
                         Instant createdAt, Instant constitutedAt, Instant maturesAt, Instant paidAt,
                         Instant updatedAt, int stepAttempts, Instant nextTimeoutAt, AttentionReason attentionReason,
                         String correlationId) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.ownerId = Objects.requireNonNull(ownerId);
        this.accountNumber = Objects.requireNonNull(accountNumber);
        this.principal = Objects.requireNonNull(principal);
        this.termDays = termDays;
        this.annualRate = Objects.requireNonNull(annualRate);
        this.interest = Objects.requireNonNull(interest);
        this.status = Objects.requireNonNull(status);
        this.failureReason = failureReason;
        this.createdAt = Objects.requireNonNull(createdAt);
        this.constitutedAt = constitutedAt;
        this.maturesAt = maturesAt;
        this.paidAt = paidAt;
        this.updatedAt = Objects.requireNonNull(updatedAt);
        this.stepAttempts = stepAttempts;
        this.nextTimeoutAt = nextTimeoutAt;
        this.attentionReason = attentionReason;
        this.correlationId = correlationId;
    }

    /**
     * A new deposit in {@code PENDING}; {@link #debitCommand()} is the command to send. The rate and the interest are
     * frozen here (taken from {@code quote}) and never recomputed. {@code correlationId} is the one of the request
     * that created it: the commands re-sent later keep it.
     */
    public static FixedDeposit start(UUID id, UUID ownerId, String accountNumber, Money principal, int termDays,
                                     RateTable.Quote quote, Instant now, TimeoutPolicy policy, String correlationId) {
        return new FixedDeposit(id, ownerId, accountNumber, principal, termDays, quote.annualRate(),
                quote.interest(), FixedDepositStatus.PENDING, null, now, null, null, null, now, 1,
                now.plus(policy.timeout(1)), null, correlationId);
    }

    /** Rebuilds a stored deposit (persistence adapter). */
    public static FixedDeposit restore(UUID id, UUID ownerId, String accountNumber, Money principal, int termDays,
                                       BigDecimal annualRate, Money interest, FixedDepositStatus status,
                                       String failureReason, Instant createdAt, Instant constitutedAt,
                                       Instant maturesAt, Instant paidAt, Instant updatedAt, int stepAttempts,
                                       Instant nextTimeoutAt, AttentionReason attentionReason, String correlationId) {
        return new FixedDeposit(id, ownerId, accountNumber, principal, termDays, annualRate, interest, status,
                failureReason, createdAt, constitutedAt, maturesAt, paidAt, updatedAt, stepAttempts, nextTimeoutAt,
                attentionReason, correlationId);
    }

    // ---- deterministic operationIds: a retried command is recognised by accounts-service ----

    public static UUID debitOperationId(UUID depositId) {
        return operationId(depositId, "debit");
    }

    public static UUID payoutOperationId(UUID depositId) {
        return operationId(depositId, "payout");
    }

    private static UUID operationId(UUID depositId, String step) {
        return UUID.nameUUIDFromBytes((depositId + ":" + step).getBytes(StandardCharsets.UTF_8));
    }

    // ---- commands ----

    public FixedDepositAction.SendDebit debitCommand() {
        return new FixedDepositAction.SendDebit(debitOperationId(id), id, accountNumber, ownerId, principal,
                EntryType.FIXED_DEPOSIT_DEBIT, null);
    }

    public Money payoutAmount() {
        return principal.plus(interest);
    }

    private FixedDepositAction.SendCredit payoutCommand() {
        return new FixedDepositAction.SendCredit(payoutOperationId(id), id, accountNumber, payoutAmount(),
                EntryType.FIXED_DEPOSIT_PAYOUT, null);
    }

    // ---- constitution ----

    /**
     * {@code AccountDebited} of the debit step: PENDING → ACTIVE. {@code maturesAt = now + termDays x dayLength}.
     */
    public void onDebited(UUID operationId, Instant now, DayLength dayLength) {
        require(FixedDepositStatus.PENDING, debitOperationId(id), operationId, "AccountDebited");
        status = FixedDepositStatus.ACTIVE;
        constitutedAt = now;
        maturesAt = dayLength.maturityFrom(now, termDays);
        updatedAt = now;
        stepAttempts = 0;
        nextTimeoutAt = null; // ACTIVE waits for time, not for a reply
    }

    /** {@code AccountDebitRejected} of the debit step: PENDING → FAILED (nothing was debited, nothing to pay). */
    public void onDebitRejected(UUID operationId, String reason, Instant now) {
        require(FixedDepositStatus.PENDING, debitOperationId(id), operationId, "AccountDebitRejected");
        failureReason = reason;
        finish(FixedDepositStatus.FAILED, now);
    }

    // ---- payout ----

    /**
     * Maturity (job): ACTIVE with {@code maturesAt <= now} → MATURING, {@code stepAttempts = 1}, the payout command to
     * send. Empty (and nothing changes) in any other state or before {@code maturesAt}.
     */
    public Optional<FixedDepositAction> onMaturity(Instant now, TimeoutPolicy policy) {
        if (status != FixedDepositStatus.ACTIVE || maturesAt == null || maturesAt.isAfter(now)) {
            return Optional.empty();
        }
        status = FixedDepositStatus.MATURING;
        updatedAt = now;
        stepAttempts = 1;
        nextTimeoutAt = now.plus(policy.timeout(1));
        return Optional.of(payoutCommand());
    }

    /** {@code AccountCredited} of the payout step: MATURING → PAID. */
    public void onCredited(UUID operationId, Instant now) {
        require(FixedDepositStatus.MATURING, payoutOperationId(id), operationId, "AccountCredited");
        paidAt = now;
        finish(FixedDepositStatus.PAID, now);
    }

    /** {@code AccountCreditRejected} of the payout step: MATURING → REQUIRES_ATTENTION (PAYOUT_REJECTED). */
    public FixedDepositAction onCreditRejected(UUID operationId, String reason, Instant now) {
        require(FixedDepositStatus.MATURING, payoutOperationId(id), operationId, "AccountCreditRejected");
        attentionReason = AttentionReason.PAYOUT_REJECTED;
        finish(FixedDepositStatus.REQUIRES_ATTENTION, now);
        return new FixedDepositAction.RequireAttention(id, reason);
    }

    // ---- timeout (SPEC-008 rules) ----

    /**
     * The reply of the current step did not arrive in time. Only in {@code PENDING} or {@code MATURING} with
     * {@code nextTimeoutAt <= now}; anywhere else (ACTIVE included) it is a no-op (empty result).
     * <ul>
     *     <li>attempts left: the <em>same</em> command is returned to be sent again and the next deadline is
     *     {@code now + timeout(stepAttempts)} (evaluated with the count after the increment);</li>
     *     <li>no attempts left: {@code REQUIRES_ATTENTION} with {@code DEBIT_TIMEOUT} / {@code PAYOUT_TIMEOUT}; the
     *     result is a {@link FixedDepositAction.GaveUp} (nothing is sent).</li>
     * </ul>
     */
    public Optional<FixedDepositAction> onTimeout(Instant now, TimeoutPolicy policy) {
        if (!status.isWaiting() || nextTimeoutAt == null || nextTimeoutAt.isAfter(now)) {
            return Optional.empty();
        }
        if (stepAttempts < policy.maxAttempts()) {
            stepAttempts++;
            nextTimeoutAt = now.plus(policy.timeout(stepAttempts));
            return Optional.of(status == FixedDepositStatus.PENDING ? debitCommand() : payoutCommand());
        }
        FixedDepositStatus waitingIn = status;
        attentionReason = waitingIn == FixedDepositStatus.PENDING
                ? AttentionReason.DEBIT_TIMEOUT : AttentionReason.PAYOUT_TIMEOUT;
        finish(FixedDepositStatus.REQUIRES_ATTENTION, now);
        return Optional.of(new FixedDepositAction.GaveUp(id, waitingIn, attentionReason));
    }

    // ---- internals ----

    private void require(FixedDepositStatus expected, UUID expectedOperationId, UUID operationId, String reply) {
        if (status != expected || !expectedOperationId.equals(operationId)) {
            throw new InvalidTransitionException(reply + " does not fit the fixed deposit (status " + status + ")");
        }
    }

    /** Enters a final state: nothing is awaited any more. */
    private void finish(FixedDepositStatus next, Instant now) {
        status = next;
        updatedAt = now;
        nextTimeoutAt = null;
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

    public Currency currency() {
        return principal.currency();
    }

    public Money principal() {
        return principal;
    }

    public int termDays() {
        return termDays;
    }

    /** TNA in percent, scale 2, frozen at creation. */
    public BigDecimal annualRate() {
        return annualRate;
    }

    public Money interest() {
        return interest;
    }

    public FixedDepositStatus status() {
        return status;
    }

    public String failureReason() {
        return failureReason;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant constitutedAt() {
        return constitutedAt;
    }

    public Instant maturesAt() {
        return maturesAt;
    }

    public Instant paidAt() {
        return paidAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    /** How many times the command of the current step has been sent (internal). */
    public int stepAttempts() {
        return stepAttempts;
    }

    /** When the current step times out; {@code null} in ACTIVE and final states (internal). */
    public Instant nextTimeoutAt() {
        return nextTimeoutAt;
    }

    /** Why the deposit is in {@code REQUIRES_ATTENTION}; {@code null} otherwise (internal). */
    public AttentionReason attentionReason() {
        return attentionReason;
    }

    /** Correlation id of the request that created the deposit (internal); may be {@code null}. */
    public String correlationId() {
        return correlationId;
    }
}
