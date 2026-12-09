package com.homebanking.transfers.domain;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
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
    private TransferStatus status;
    private String failureReason;
    private String reversalFailureReason;
    private boolean compensated;
    private Instant updatedAt;

    private Transfer(UUID id, String sourceAccountNumber, String destinationAccountNumber, UUID requestedBy,
                     Money amount, String description, TransferStatus status, String failureReason,
                     String reversalFailureReason, boolean compensated, Instant createdAt, Instant updatedAt) {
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
    }

    /** A new transfer in {@code PENDING}; {@link #debitCommand()} is the command to send. */
    public static Transfer start(UUID id, String sourceAccountNumber, String destinationAccountNumber,
                                 UUID requestedBy, Money amount, String description, Instant now) {
        if (description != null && description.length() > DESCRIPTION_MAX_LENGTH) {
            throw new IllegalArgumentException("description must be at most " + DESCRIPTION_MAX_LENGTH + " characters");
        }
        return new Transfer(id, sourceAccountNumber, destinationAccountNumber, requestedBy, amount, description,
                TransferStatus.PENDING, null, null, false, now, now);
    }

    /** Rebuilds a stored transfer (persistence adapter). */
    public static Transfer restore(UUID id, String sourceAccountNumber, String destinationAccountNumber,
                                   UUID requestedBy, Money amount, String description, TransferStatus status,
                                   String failureReason, String reversalFailureReason, boolean compensated,
                                   Instant createdAt, Instant updatedAt) {
        return new Transfer(id, sourceAccountNumber, destinationAccountNumber, requestedBy, amount, description,
                status, failureReason, reversalFailureReason, compensated, createdAt, updatedAt);
    }

    /** A copy without the failure reasons: what a caller who does not own the source account may see. */
    public Transfer withoutFailureReasons() {
        return new Transfer(id, sourceAccountNumber, destinationAccountNumber, requestedBy, amount, description,
                status, null, null, compensated, createdAt, updatedAt);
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

    // ---- transitions (one per reply) ----

    /** {@code AccountDebited} of the debit step: PENDING → DEBITED, then credit the destination. */
    public TransferAction onDebited(UUID operationId, Instant now) {
        require(TransferStatus.PENDING, debitOperationId(id), operationId, "AccountDebited");
        move(TransferStatus.DEBITED, now);
        return new TransferAction.SendCredit(creditOperationId(id), id, destinationAccountNumber, amount,
                EntryType.TRANSFER_IN, description);
    }

    /** {@code AccountDebitRejected} of the debit step: PENDING → FAILED (nothing to compensate). */
    public TransferAction onDebitRejected(UUID operationId, String reason, Instant now) {
        require(TransferStatus.PENDING, debitOperationId(id), operationId, "AccountDebitRejected");
        fail(reason, false, now);
        return failedEvent(now);
    }

    /**
     * {@code AccountCredited}: for the credit step DEBITED → COMPLETED; for the reversal step COMPENSATING → FAILED
     * with {@code compensated=true}.
     */
    public TransferAction onCredited(UUID operationId, Instant now) {
        if (status == TransferStatus.DEBITED && creditOperationId(id).equals(operationId)) {
            move(TransferStatus.COMPLETED, now);
            return new TransferAction.PublishCompleted(id, sourceAccountNumber, destinationAccountNumber, amount, now);
        }
        require(TransferStatus.COMPENSATING, reversalOperationId(id), operationId, "AccountCredited");
        fail(failureReason, true, now);
        return failedEvent(now);
    }

    /**
     * {@code AccountCreditRejected}: for the credit step DEBITED → COMPENSATING (reversal to the source); for the
     * reversal step COMPENSATING → REQUIRES_ATTENTION.
     */
    public TransferAction onCreditRejected(UUID operationId, String reason, Instant now) {
        if (status == TransferStatus.DEBITED && creditOperationId(id).equals(operationId)) {
            failureReason = reason;
            move(TransferStatus.COMPENSATING, now);
            return new TransferAction.SendCredit(reversalOperationId(id), id, sourceAccountNumber, amount,
                    EntryType.TRANSFER_REVERSAL, "Reversal of transfer " + id);
        }
        require(TransferStatus.COMPENSATING, reversalOperationId(id), operationId, "AccountCreditRejected");
        reversalFailureReason = reason;
        move(TransferStatus.REQUIRES_ATTENTION, now);
        return new TransferAction.RequireAttention(id, reason);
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
        move(TransferStatus.FAILED, now);
    }

    private void move(TransferStatus next, Instant now) {
        status = next;
        updatedAt = now;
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
}
