package com.homebanking.transfers.domain;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A transfer saga instance and its state machine (docs/EVENTS.md):
 * <pre>
 * PENDING ── debit rejected ──────────────────────────► FAILED (compensated=false)
 *    └─ debited ─► DEBITED ── credited ───────────────► COMPLETED
 *                     └─ credit rejected ─► COMPENSATING ── credited (reversal) ──► FAILED (compensated=true)
 *                                                └─ credit rejected (reversal) ──► REQUIRES_ATTENTION
 * </pre>
 * Each {@code on...} method validates the state <em>and</em> the step the reply belongs to (its operationId, never
 * the state alone: an {@code AccountCredited} for the credit step is not the reversal's), changes the state and
 * returns what must be sent next. Anything else throws {@link InvalidTransitionException} and changes nothing.
 * <p>
 * Timeouts (SPEC-008): every waiting state ({@code PENDING}, {@code DEBITED}, {@code COMPENSATING}) has a
 * {@code nextTimeoutAt}. {@link #onTimeout} re-sends the same command (same operationId) and, when the attempts of the
 * step are exhausted, gives up with {@code REQUIRES_ATTENTION}. A timeout never decides an outcome.
 */
public final class Transfer {

    public static final int DESCRIPTION_MAX_LENGTH = 140;

    private final UUID id;
    private final String sourceAccountNumber;
    private final String destinationAccountNumber;
    private final UUID requestedBy;
    private final Money amount;
    private final String description;
    private final Instant createdAt;
    private final String correlationId;
    private TransferStatus status;
    private String failureReason;
    private String reversalFailureReason;
    private boolean compensated;
    private Instant updatedAt;
    private int stepAttempts;
    private Instant nextTimeoutAt;
    private AttentionReason attentionReason;

    private Transfer(UUID id, String sourceAccountNumber, String destinationAccountNumber, UUID requestedBy,
                     Money amount, String description, TransferStatus status, String failureReason,
                     String reversalFailureReason, boolean compensated, Instant createdAt, Instant updatedAt,
                     int stepAttempts, Instant nextTimeoutAt, AttentionReason attentionReason,
                     String correlationId) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.sourceAccountNumber = Objects.requireNonNull(sourceAccountNumber);
        this.destinationAccountNumber = Objects.requireNonNull(destinationAccountNumber);
        this.requestedBy = Objects.requireNonNull(requestedBy);
        this.amount = Objects.requireNonNull(amount);
        this.description = description;
        this.status = Objects.requireNonNull(status);
        this.failureReason = failureReason;
        this.reversalFailureReason = reversalFailureReason;
        this.compensated = compensated;
        this.createdAt = Objects.requireNonNull(createdAt);
        this.updatedAt = Objects.requireNonNull(updatedAt);
        this.stepAttempts = stepAttempts;
        this.nextTimeoutAt = nextTimeoutAt;
        this.attentionReason = attentionReason;
        this.correlationId = correlationId;
    }

    /** A new transfer in {@code PENDING} with the default timeout policy. */
    public static Transfer start(UUID id, String sourceAccountNumber, String destinationAccountNumber,
                                 UUID requestedBy, Money amount, String description, Instant now) {
        return start(id, sourceAccountNumber, destinationAccountNumber, requestedBy, amount, description, now,
                TimeoutPolicy.defaults(), null);
    }

    /**
     * A new transfer in {@code PENDING}; {@link #debitCommand()} is the command to send. {@code correlationId} is the
     * one of the request that started the saga: the commands re-sent on a timeout keep it.
     */
    public static Transfer start(UUID id, String sourceAccountNumber, String destinationAccountNumber,
                                 UUID requestedBy, Money amount, String description, Instant now,
                                 TimeoutPolicy policy, String correlationId) {
        if (description != null && description.length() > DESCRIPTION_MAX_LENGTH) {
            throw new IllegalArgumentException("description must be at most " + DESCRIPTION_MAX_LENGTH + " characters");
        }
        return new Transfer(id, sourceAccountNumber, destinationAccountNumber, requestedBy, amount, description,
                TransferStatus.PENDING, null, null, false, now, now, 1, now.plus(policy.timeout(1)), null,
                correlationId);
    }

    /** Rebuilds a stored transfer without timeout data (waiting states get one attempt and no deadline). */
    public static Transfer restore(UUID id, String sourceAccountNumber, String destinationAccountNumber,
                                   UUID requestedBy, Money amount, String description, TransferStatus status,
                                   String failureReason, String reversalFailureReason, boolean compensated,
                                   Instant createdAt, Instant updatedAt) {
        return restore(id, sourceAccountNumber, destinationAccountNumber, requestedBy, amount, description, status,
                failureReason, reversalFailureReason, compensated, createdAt, updatedAt, 1, null, null, null);
    }

    /** Rebuilds a stored transfer (persistence adapter). */
    public static Transfer restore(UUID id, String sourceAccountNumber, String destinationAccountNumber,
                                   UUID requestedBy, Money amount, String description, TransferStatus status,
                                   String failureReason, String reversalFailureReason, boolean compensated,
                                   Instant createdAt, Instant updatedAt, int stepAttempts, Instant nextTimeoutAt,
                                   AttentionReason attentionReason, String correlationId) {
        return new Transfer(id, sourceAccountNumber, destinationAccountNumber, requestedBy, amount, description,
                status, failureReason, reversalFailureReason, compensated, createdAt, updatedAt, stepAttempts,
                nextTimeoutAt, attentionReason, correlationId);
    }

    /** A copy without the failure reasons: what a caller who does not own the source account may see. */
    public Transfer withoutFailureReasons() {
        return new Transfer(id, sourceAccountNumber, destinationAccountNumber, requestedBy, amount, description,
                status, null, null, compensated, createdAt, updatedAt, stepAttempts, nextTimeoutAt, attentionReason,
                correlationId);
    }

    // ---- deterministic operationIds: a retried command is recognised by accounts-service ----

    public static UUID debitOperationId(UUID transferId) {
        return operationId(transferId, "debit");
    }

    public static UUID creditOperationId(UUID transferId) {
        return operationId(transferId, "credit");
    }

    public static UUID reversalOperationId(UUID transferId) {
        return operationId(transferId, "reversal");
    }

    private static UUID operationId(UUID transferId, String step) {
        return UUID.nameUUIDFromBytes((transferId + ":" + step).getBytes(StandardCharsets.UTF_8));
    }

    // ---- commands ----

    public TransferAction.SendDebit debitCommand() {
        return new TransferAction.SendDebit(debitOperationId(id), id, sourceAccountNumber, requestedBy, amount,
                EntryType.TRANSFER_OUT, description);
    }

    private TransferAction.SendCredit creditCommand() {
        return new TransferAction.SendCredit(creditOperationId(id), id, destinationAccountNumber, amount,
                EntryType.TRANSFER_IN, description);
    }

    private TransferAction.SendCredit reversalCommand() {
        return new TransferAction.SendCredit(reversalOperationId(id), id, sourceAccountNumber, amount,
                EntryType.TRANSFER_REVERSAL, "Reversal of transfer " + id);
    }

    // ---- transitions (one per reply) ----

    public TransferAction onDebited(UUID operationId, Instant now) {
        return onDebited(operationId, now, TimeoutPolicy.defaults());
    }

    /** {@code AccountDebited} of the debit step: PENDING → DEBITED, then credit the destination. */
    public TransferAction onDebited(UUID operationId, Instant now, TimeoutPolicy policy) {
        require(TransferStatus.PENDING, debitOperationId(id), operationId, "AccountDebited");
        waitIn(TransferStatus.DEBITED, now, policy);
        return creditCommand();
    }

    public TransferAction onDebitRejected(UUID operationId, String reason, Instant now) {
        return onDebitRejected(operationId, reason, now, TimeoutPolicy.defaults());
    }

    /** {@code AccountDebitRejected} of the debit step: PENDING → FAILED (nothing to compensate). */
    public TransferAction onDebitRejected(UUID operationId, String reason, Instant now, TimeoutPolicy policy) {
        require(TransferStatus.PENDING, debitOperationId(id), operationId, "AccountDebitRejected");
        fail(reason, false, now);
        return failedEvent(now);
    }

    public TransferAction onCredited(UUID operationId, Instant now) {
        return onCredited(operationId, now, TimeoutPolicy.defaults());
    }

    /**
     * {@code AccountCredited}: for the credit step DEBITED → COMPLETED; for the reversal step COMPENSATING → FAILED
     * with {@code compensated=true}.
     */
    public TransferAction onCredited(UUID operationId, Instant now, TimeoutPolicy policy) {
        if (status == TransferStatus.DEBITED && creditOperationId(id).equals(operationId)) {
            finish(TransferStatus.COMPLETED, now);
            return new TransferAction.PublishCompleted(id, sourceAccountNumber, destinationAccountNumber, amount, now);
        }
        require(TransferStatus.COMPENSATING, reversalOperationId(id), operationId, "AccountCredited");
        fail(failureReason, true, now);
        return failedEvent(now);
    }

    public TransferAction onCreditRejected(UUID operationId, String reason, Instant now) {
        return onCreditRejected(operationId, reason, now, TimeoutPolicy.defaults());
    }

    /**
     * {@code AccountCreditRejected}: for the credit step DEBITED → COMPENSATING (reversal to the source); for the
     * reversal step COMPENSATING → REQUIRES_ATTENTION.
     */
    public TransferAction onCreditRejected(UUID operationId, String reason, Instant now, TimeoutPolicy policy) {
        if (status == TransferStatus.DEBITED && creditOperationId(id).equals(operationId)) {
            failureReason = reason;
            waitIn(TransferStatus.COMPENSATING, now, policy);
            return reversalCommand();
        }
        require(TransferStatus.COMPENSATING, reversalOperationId(id), operationId, "AccountCreditRejected");
        reversalFailureReason = reason;
        attentionReason = AttentionReason.REVERSAL_REJECTED;
        finish(TransferStatus.REQUIRES_ATTENTION, now);
        return new TransferAction.RequireAttention(id, reason);
    }

    // ---- timeout (SPEC-008) ----

    /**
     * The reply of the current step did not arrive in time. Only in {@code PENDING}, {@code DEBITED} or
     * {@code COMPENSATING} with {@code nextTimeoutAt <= now}; anywhere else it is a no-op (empty result).
     * <ul>
     *     <li>attempts left: the <em>same</em> command (same operationId and payload) is returned to be sent again and
     *     the next deadline is {@code now + timeout(stepAttempts)};</li>
     *     <li>no attempts left: {@code REQUIRES_ATTENTION} with the {@link AttentionReason} of the step; the result is
     *     a {@link TransferAction.GaveUp} (nothing is sent or published).</li>
     * </ul>
     * {@code failureReason} and {@code compensated} never change.
     */
    public Optional<TransferAction> onTimeout(Instant now, TimeoutPolicy policy) {
        if (status.isFinal() || nextTimeoutAt == null || nextTimeoutAt.isAfter(now)) {
            return Optional.empty();
        }
        if (stepAttempts < policy.maxAttempts()) {
            stepAttempts++;
            nextTimeoutAt = now.plus(policy.timeout(stepAttempts));
            return Optional.of(switch (status) {
                case PENDING -> debitCommand();
                case DEBITED -> creditCommand();
                default -> reversalCommand();
            });
        }
        TransferStatus waitingIn = status;
        attentionReason = switch (waitingIn) {
            case PENDING -> AttentionReason.DEBIT_TIMEOUT;
            case DEBITED -> AttentionReason.CREDIT_TIMEOUT;
            default -> AttentionReason.REVERSAL_TIMEOUT;
        };
        finish(TransferStatus.REQUIRES_ATTENTION, now);
        return Optional.of(new TransferAction.GaveUp(id, waitingIn, attentionReason));
    }

    // ---- internals ----

    private void require(TransferStatus expected, UUID expectedOperationId, UUID operationId, String reply) {
        if (status != expected || !expectedOperationId.equals(operationId)) {
            throw new InvalidTransitionException(reply + " does not fit the transfer (status " + status + ")");
        }
    }

    private void fail(String reason, boolean wasCompensated, Instant now) {
        failureReason = reason;
        compensated = wasCompensated;
        finish(TransferStatus.FAILED, now);
    }

    /** Enters a waiting state: the command of the new step is sent once, and may time out. */
    private void waitIn(TransferStatus next, Instant now, TimeoutPolicy policy) {
        status = next;
        updatedAt = now;
        stepAttempts = 1;
        nextTimeoutAt = now.plus(policy.timeout(1));
    }

    /** Enters a final state: nothing is awaited any more. */
    private void finish(TransferStatus next, Instant now) {
        status = next;
        updatedAt = now;
        nextTimeoutAt = null;
    }

    private TransferAction failedEvent(Instant now) {
        return new TransferAction.PublishFailed(id, sourceAccountNumber, destinationAccountNumber, amount,
                failureReason, compensated, now);
    }

    // ---- getters ----

    public UUID id() {
        return id;
    }

    public String sourceAccountNumber() {
        return sourceAccountNumber;
    }

    public String destinationAccountNumber() {
        return destinationAccountNumber;
    }

    public UUID requestedBy() {
        return requestedBy;
    }

    public Money amount() {
        return amount;
    }

    public String description() {
        return description;
    }

    public TransferStatus status() {
        return status;
    }

    public String failureReason() {
        return failureReason;
    }

    /** Why the reversal was rejected (internal, never exposed by REST). */
    public String reversalFailureReason() {
        return reversalFailureReason;
    }

    public boolean compensated() {
        return compensated;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    /** How many times the command of the current step has been sent (internal). */
    public int stepAttempts() {
        return stepAttempts;
    }

    /** When the current step times out; {@code null} in final states (internal). */
    public Instant nextTimeoutAt() {
        return nextTimeoutAt;
    }

    /** Why the transfer is in {@code REQUIRES_ATTENTION}; {@code null} otherwise (internal). */
    public AttentionReason attentionReason() {
        return attentionReason;
    }

    /** Correlation id of the request that started the saga (internal); may be {@code null}. */
    public String correlationId() {
        return correlationId;
    }
}
