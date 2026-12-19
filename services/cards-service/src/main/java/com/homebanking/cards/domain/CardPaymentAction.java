package com.homebanking.cards.domain;

import java.util.UUID;

/**
 * What must happen because the payment changed state: a command to accounts-service or an alert. Saved in the same
 * transaction as the state change (outbox). This service publishes no events (D-016-07).
 */
public sealed interface CardPaymentAction {

    /** {@code DebitAccount} to the account. */
    record SendDebit(UUID operationId, UUID sagaId, String accountNumber, UUID requestedBy, Money amount,
                     EntryType entryType, String description) implements CardPaymentAction {
    }

    /** The attempts ran out: the payment is now {@code REQUIRES_ATTENTION}. Nothing is sent. */
    record GaveUp(UUID paymentId, CardPaymentStatus waitingIn, AttentionReason reason) implements CardPaymentAction {
    }
}
