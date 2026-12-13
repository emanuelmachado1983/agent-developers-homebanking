package com.homebanking.fixeddeposits.domain;

import java.util.UUID;

/**
 * What must happen because the deposit changed state: a command to accounts-service or an alert. Saved in the same
 * transaction as the state change (outbox). This service publishes no events (D-010-06).
 */
public sealed interface FixedDepositAction {

    /** {@code DebitAccount} to the account (constitution). */
    record SendDebit(UUID operationId, UUID sagaId, String accountNumber, UUID requestedBy, Money amount,
                     EntryType entryType, String description) implements FixedDepositAction {
    }

    /** {@code CreditAccount} to the same account (payout of capital + interest). */
    record SendCredit(UUID operationId, UUID sagaId, String accountNumber, Money amount, EntryType entryType,
                      String description) implements FixedDepositAction {
    }

    /** The payout was rejected: the money is debited and could not be returned. Needs a human; nothing is sent. */
    record RequireAttention(UUID depositId, String rejectionReason) implements FixedDepositAction {
    }

    /** The attempts of a step ran out: the deposit is now {@code REQUIRES_ATTENTION}. Nothing is sent. */
    record GaveUp(UUID depositId, FixedDepositStatus waitingIn, AttentionReason reason)
            implements FixedDepositAction {
    }
}
