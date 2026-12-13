package com.homebanking.fixeddeposits.domain;

/** Why a fixed deposit is in {@code REQUIRES_ATTENTION} (internal, never exposed by REST). */
public enum AttentionReason {
    DEBIT_TIMEOUT,
    PAYOUT_REJECTED,
    PAYOUT_TIMEOUT
}
