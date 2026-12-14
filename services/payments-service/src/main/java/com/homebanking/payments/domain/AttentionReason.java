package com.homebanking.payments.domain;

/** Why a payment is in {@code REQUIRES_ATTENTION} (internal, never exposed by REST). */
public enum AttentionReason {
    DEBIT_TIMEOUT
}
