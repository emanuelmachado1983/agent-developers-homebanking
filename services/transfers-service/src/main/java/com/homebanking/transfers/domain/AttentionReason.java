package com.homebanking.transfers.domain;

/** Why a transfer is in {@code REQUIRES_ATTENTION} (internal, never exposed by REST). */
public enum AttentionReason {
    REVERSAL_REJECTED,
    DEBIT_TIMEOUT,
    CREDIT_TIMEOUT,
    REVERSAL_TIMEOUT
}
