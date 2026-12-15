package com.homebanking.loans.domain;

import java.util.UUID;

/**
 * What must happen because the loan changed state: a command to accounts-service or an alert. Saved in the same
 * transaction as the state change (outbox). This service publishes no events (D-014-08).
 */
public sealed interface LoanAction {

    /** {@code DebitAccount} from the loan's account (an installment attempt). */
    record SendDebit(UUID operationId, UUID sagaId, String accountNumber, UUID requestedBy, Money amount,
                     EntryType entryType, String description) implements LoanAction {
    }

    /** {@code CreditAccount} to the loan's account (the disbursement). */
    record SendCredit(UUID operationId, UUID sagaId, String accountNumber, Money amount, EntryType entryType,
                      String description) implements LoanAction {
    }

    /** An installment was rejected for a reason other than funds. Needs a human; nothing is sent. */
    record RequireAttention(UUID loanId, int installmentNumber, String rejectionReason) implements LoanAction {
    }

    /**
     * The attempts of a step ran out: the loan is now {@code REQUIRES_ATTENTION}. Nothing is sent.
     * {@code installmentNumber} is 0 for the disbursement.
     */
    record GaveUp(UUID loanId, LoanStatus waitingIn, int installmentNumber, AttentionReason reason)
            implements LoanAction {
    }
}
