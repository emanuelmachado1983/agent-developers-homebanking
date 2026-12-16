package com.homebanking.cards.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A credit card: one per owner, ARS, fixed limit. Holds the debt (everything owed, billed or not) and the date of the
 * next statement closing. Every change happens under the pessimistic write lock of the card (purchase, closing,
 * payment outcome). Status and available credit are derived, never stored.
 */
public final class Card {

    private final UUID id;
    private final UUID ownerId;
    private final String last4;
    private final Money creditLimit;
    private final Instant issuedAt;
    private Money debt;
    private int statementsClosed;
    private Instant nextClosingAt;

    private Card(UUID id, UUID ownerId, String last4, Money creditLimit, Money debt, Instant issuedAt,
                 int statementsClosed, Instant nextClosingAt) {
        this.id = Objects.requireNonNull(id);
        this.ownerId = Objects.requireNonNull(ownerId);
        if (last4 == null || !last4.matches("[0-9]{4}")) {
            throw new IllegalArgumentException("last4 must be 4 digits");
        }
        this.last4 = last4;
        this.creditLimit = Objects.requireNonNull(creditLimit);
        this.debt = Objects.requireNonNull(debt);
        this.issuedAt = Objects.requireNonNull(issuedAt);
        this.statementsClosed = statementsClosed;
        this.nextClosingAt = Objects.requireNonNull(nextClosingAt);
    }

    /** A new card with no debt; the first closing is {@code issuedAt + cycle-days x day-length}. */
    public static Card issue(UUID id, UUID ownerId, String last4, CardPolicy policy, Instant now) {
        return new Card(id, ownerId, last4, policy.creditLimit(), Money.zero(Currency.ARS), now, 0,
                policy.closingAt(now, 1));
    }

    /** Rebuilds a stored card (persistence adapter). */
    public static Card restore(UUID id, UUID ownerId, String last4, Money creditLimit, Money debt, Instant issuedAt,
                               int statementsClosed, Instant nextClosingAt) {
        return new Card(id, ownerId, last4, creditLimit, debt, issuedAt, statementsClosed, nextClosingAt);
    }

    /** {@code max(0, creditLimit - debt)}. */
    public Money availableCredit() {
        return creditLimit.minusFloorZero(debt);
    }

    /**
     * A purchase adds its full amount to the debt (D-016-05/06 order: blocked first, then credit).
     *
     * @throws CardBlockedException        the card is {@code BLOCKED}
     * @throws InsufficientCreditException the amount is above the available credit
     */
    public void registerPurchase(Money amount, CardStatus status) {
        if (status == CardStatus.BLOCKED) {
            throw new CardBlockedException();
        }
        if (amount.isGreaterThan(availableCredit())) {
            throw new InsufficientCreditException();
        }
        debt = debt.plus(amount);
    }

    /** A COMPLETED payment subtracts its amount from the debt. */
    public void onPaymentCompleted(Money amount) {
        debt = debt.minus(amount);
    }

    /**
     * A statement was closed: its interest joins the debt (the charges were already in it) and the next closing moves
     * one cycle forward.
     */
    public void onStatementClosed(Statement statement, CardPolicy policy) {
        if (statement.number() != statementsClosed + 1) {
            throw new IllegalStateException("statement out of sequence");
        }
        debt = debt.plus(statement.interest());
        statementsClosed = statement.number();
        nextClosingAt = policy.closingAt(issuedAt, statementsClosed + 1);
    }

    public UUID id() {
        return id;
    }

    public UUID ownerId() {
        return ownerId;
    }

    public String last4() {
        return last4;
    }

    public Money creditLimit() {
        return creditLimit;
    }

    public Money debt() {
        return debt;
    }

    public Instant issuedAt() {
        return issuedAt;
    }

    /** Number of the last closed statement, {@code 0} before the first closing. */
    public int statementsClosed() {
        return statementsClosed;
    }

    public Instant nextClosingAt() {
        return nextClosingAt;
    }
}
