package com.homebanking.transfers.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * What must happen because the transfer changed state: a command to accounts-service, a final event, or an alert.
 * Saved in the same transaction as the state change (outbox).
 */
public sealed interface TransferAction {

    /** {@code DebitAccount} to the source account. */
    record SendDebit(UUID operationId, UUID sagaId, String accountNumber, UUID requestedBy, Money amount,
                     EntryType entryType, String description) implements TransferAction {
    }

    /** {@code CreditAccount} to the destination (TRANSFER_IN) or, as a reversal, to the source (TRANSFER_REVERSAL). */
    record SendCredit(UUID operationId, UUID sagaId, String accountNumber, Money amount, EntryType entryType,
                      String description) implements TransferAction {
    }

    /** {@code TransferCompleted} on transfers.events. */
    record PublishCompleted(UUID transferId, String sourceAccountNumber, String destinationAccountNumber,
                            Money amount, Instant completedAt) implements TransferAction {
    }

    /** {@code TransferFailed} on transfers.events. */
    record PublishFailed(UUID transferId, String sourceAccountNumber, String destinationAccountNumber, Money amount,
                         String reason, boolean compensated, Instant failedAt) implements TransferAction {
    }

    /** The reversal was rejected: money is debited and could not be returned. Needs a human; no message is sent. */
    record RequireAttention(UUID transferId, String reversalReason) implements TransferAction {
    }
    /**
     * The attempts of a step ran out (SPEC-008): the transfer is now {@code REQUIRES_ATTENTION}. Nothing is sent and
     * no event is published (D-004-07); the saga logs the ERROR alert.
     */
    record GaveUp(UUID transferId, TransferStatus waitingIn, AttentionReason reason) implements TransferAction {
    }
}
