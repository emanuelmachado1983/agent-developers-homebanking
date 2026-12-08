package com.homebanking.accounts.domain;

/** Why a debit/credit command was rejected (docs/EVENTS.md, {@code reason}). Rejections are replies, not errors. */
public enum RejectionReason {
    ACCOUNT_NOT_FOUND,
    NOT_ACCOUNT_OWNER,
    CURRENCY_MISMATCH,
    INSUFFICIENT_FUNDS
}
