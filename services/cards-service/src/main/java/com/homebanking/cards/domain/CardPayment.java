package com.homebanking.cards.domain;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A credit card payment and its saga (docs/EVENTS.md, SPEC-016):
 * <pre>
 * PENDING ── debited ────────────────► COMPLETED
 *    ├─ debit rejected ───────────────► FAILED
 *    └─ timeouts exhausted ───────────► REQUIRES_ATTENTION (DEBIT_TIMEOUT)
 * </pre>
 * Each reply method validates the state <em>and</em> the step the reply belongs to (its operationId) and throws
 * {@link InvalidTransitionException}, changing nothing, for anything else. A timeout re-sends the same command and
 * never decides an outcome (SPEC-008 rules).
 */
public final class CardPayment {

    private final UUID id;
    private final UUID ownerId;
    private final String accountNumber;
    private final UUID cardId;
    private final String cardLast4;
    private final Money amount;
    private final Instant createdAt;
    private final String correlationId;
    private CardPaymentStatus status;
    private String failureReason;
    private Instant completedAt;
    private Instant updatedAt;
    private int stepAttempts;
    private Instant nextTimeoutAt;
    private AttentionReason attentionReason;

    private CardPayment(UUID id, UUID cardId, String cardLast4, UUID ownerId, String accountNumber, Money amount,
                        CardPaymentStatus status, String failureReason, Instant createdAt, Instant completedAt,
                        Instant updatedAt, int stepAttempts, Instant nextTimeoutAt,
                        AttentionReason attentionReason, String correlationId) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.cardId = Objects.requireNonNull(cardId);
        this.cardLast4 = Objects.requireNonNull(cardLast4);
        this.ownerId = Objects.requireNonNull(ownerId);
        this.accountNumber = Objects.requireNonNull(accountNumber);
        this.amount = Objects.requireNonNull(amount);
        this.status = Objects.requireNonNull(status);
        this.failureReason = failureReason;
        this.createdAt = Objects.requireNonNull(createdAt);
        this.completedAt = completedAt;
        this.updatedAt = Objects.requireNonNull(updatedAt);
        this.stepAttempts = stepAttempts;
        this.nextTimeoutAt = nextTimeoutAt;
        this.attentionReason = attentionReason;
        this.correlationId = correlationId;
    }

    /**
     * A new payment in {@code PENDING}; {@link #debitCommand()} is the command to send. {@code correlationId} is the
     * one of the request that created it: the commands re-sent later keep it.
     */
    public static CardPayment start(UUID id, Card card, String accountNumber, Money amount, Instant now,
                                    TimeoutPolicy policy, String correlationId) {
        return new CardPayment(id, card.id(), card.last4(), card.ownerId(), accountNumber, amount,
                CardPaymentStatus.PENDING, null, now, null, now, 1, now.plus(policy.timeout(1)), null, correlationId);
    }

    /** Rebuilds a stored payment (persistence adapter). */
    public static CardPayment restore(UUID id, UUID cardId, String cardLast4, UUID ownerId, String accountNumber,
                                      Money amount, CardPaymentStatus status, String failureReason, Instant createdAt,
                                      Instant completedAt, Instant updatedAt, int stepAttempts,
                                      Instant nextTimeoutAt, AttentionReason attentionReason,
                                      String correlationId) {
        return new CardPayment(id, cardId, cardLast4, ownerId, accountNumber, amount, status, failureReason,
                createdAt, completedAt, updatedAt, stepAttempts, nextTimeoutAt, attentionReason, correlationId);
    }

    /** Deterministic operationId: a retried command is recognised by accounts-service. */
    public static UUID debitOperationId(UUID paymentId) {
        return UUID.nameUUIDFromBytes((paymentId + ":debit").getBytes(StandardCharsets.UTF_8));
    }

    /** {@code "Card payment •••• <last4>"} (D-016-03). */
    public String description() {
        return "Card payment •••• " + cardLast4;
    }
    public CardPaymentAction.SendDebit debitCommand() {
        return new CardPaymentAction.SendDebit(debitOperationId(id), id, accountNumber, ownerId, amount,
                EntryType.CARD_PAYMENT, description());
    }

    /** {@code AccountDebited} of the debit step: PENDING → COMPLETED. */
    public void onDebited(UUID operationId, Instant now) {
        require(operationId, "AccountDebited");
        completedAt = now;
        finish(CardPaymentStatus.COMPLETED, now);
    }

    /** {@code AccountDebitRejected} of the debit step: PENDING → FAILED (nothing was debited). */
    public void onDebitRejected(UUID operationId, String reason, Instant now) {
        require(operationId, "AccountDebitRejected");
        failureReason = reason;
        finish(CardPaymentStatus.FAILED, now);
    }

    /**
     * The reply did not arrive in time. Only in {@code PENDING} with {@code nextTimeoutAt <= now}; anywhere else it is
     * a no-op (empty result).
     * <ul>
     *     <li>attempts left: the <em>same</em> command is returned to be sent again and the next deadline is
     *     {@code now + timeout(stepAttempts)} (evaluated with the count after the increment);</li>
     *     <li>no attempts left: {@code REQUIRES_ATTENTION} with {@code DEBIT_TIMEOUT}; the result is a
     *     {@link CardPaymentAction.GaveUp} (nothing is sent).</li>
     * </ul>
     */
    public Optional<CardPaymentAction> onTimeout(Instant now, TimeoutPolicy policy) {
        if (!status.isWaiting() || nextTimeoutAt == null || nextTimeoutAt.isAfter(now)) {
            return Optional.empty();
        }
        if (stepAttempts < policy.maxAttempts()) {
            stepAttempts++;
            nextTimeoutAt = now.plus(policy.timeout(stepAttempts));
            return Optional.of(debitCommand());
        }
        CardPaymentStatus waitingIn = status;
        attentionReason = AttentionReason.DEBIT_TIMEOUT;
        finish(CardPaymentStatus.REQUIRES_ATTENTION, now);
        return Optional.of(new CardPaymentAction.GaveUp(id, waitingIn, attentionReason));
    }

    private void require(UUID operationId, String reply) {
        if (status != CardPaymentStatus.PENDING || !debitOperationId(id).equals(operationId)) {
            throw new InvalidTransitionException(reply + " does not fit the payment (status " + status + ")");
        }
    }

    /** Enters a final state: nothing is awaited any more. */
    private void finish(CardPaymentStatus next, Instant now) {
        status = next;
        updatedAt = now;
        nextTimeoutAt = null;
    }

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
        return amount.currency();
    }

    public UUID cardId() {
        return cardId;
    }

    public String cardLast4() {
        return cardLast4;
    }

    public Money amount() {
        return amount;
    }

    public CardPaymentStatus status() {
        return status;
    }

    public String failureReason() {
        return failureReason;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant completedAt() {
        return completedAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    /** How many times the debit command has been sent (internal). */
    public int stepAttempts() {
        return stepAttempts;
    }

    /** When the step times out; {@code null} in final states (internal). */
    public Instant nextTimeoutAt() {
        return nextTimeoutAt;
    }

    /** Why the payment is in {@code REQUIRES_ATTENTION}; {@code null} otherwise (internal). */
    public AttentionReason attentionReason() {
        return attentionReason;
    }

    /** Correlation id of the request that created the payment (internal); may be {@code null}. */
    public String correlationId() {
        return correlationId;
    }
}
