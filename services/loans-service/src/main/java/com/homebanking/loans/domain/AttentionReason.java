package com.homebanking.loans.domain;

/** Why a loan is in {@code REQUIRES_ATTENTION} (internal, never exposed by REST). */
public enum AttentionReason {
    DISBURSEMENT_TIMEOUT,
    INSTALLMENT_REJECTED,
    INSTALLMENT_TIMEOUT
}
