package com.homebanking.payments.domain;

import java.util.UUID;

/**
 * What must happen because the payment changed state: a command to accounts-service or an alert. Saved in the same
 * transaction as the state change (outbox). This service publishes no events (D-012-06).
 */
public sealed interface PaymentAction {

    /** {@code DebitAccount} to the account. */
    record SendDebit(UUID operationId, UUID sagaId, String accountNumber, UUID requestedBy, Money amount,
                     EntryType entryType, String description) implements PaymentAction {
    }

    /** The attempts ran out: the payment is now {@code REQUIRES_ATTENTION}. Nothing is sent. */
    record GaveUp(UUID paymentId, PaymentStatus waitingIn, AttentionReason reason) implements PaymentAction {
    }
}
