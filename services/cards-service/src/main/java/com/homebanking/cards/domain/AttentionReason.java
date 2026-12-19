package com.homebanking.cards.domain;

/** Why a card payment is in {@code REQUIRES_ATTENTION} (internal, never exposed by REST). */
public enum AttentionReason {
    DEBIT_TIMEOUT
}
