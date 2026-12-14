package com.homebanking.accounts.domain;

import java.util.Optional;

/**
 * Ledger entry types. Credits: {@code DEPOSIT}, {@code TRANSFER_IN}, {@code TRANSFER_REVERSAL},
 * {@code FIXED_DEPOSIT_PAYOUT}. Debits: {@code WITHDRAWAL}, {@code TRANSFER_OUT}, {@code FIXED_DEPOSIT_DEBIT},
 * {@code PAYMENT_DEBIT}
 * (the fixed deposit types were added in SPEC-010, {@code PAYMENT_DEBIT} in SPEC-012).
 */
public enum EntryType {
    DEPOSIT(true),
    WITHDRAWAL(false),
    TRANSFER_OUT(false),
    TRANSFER_IN(true),
    TRANSFER_REVERSAL(true),
    FIXED_DEPOSIT_DEBIT(false),
    FIXED_DEPOSIT_PAYOUT(true),
    PAYMENT_DEBIT(false);

    private final boolean credit;

    EntryType(boolean credit) {
        this.credit = credit;
    }

    public boolean isCredit() {
        return credit;
    }

    public boolean isDebit() {
        return !credit;
    }

    /** @return the type with exactly that name, or empty for null/unknown names (case sensitive) */
    public static Optional<EntryType> fromName(String name) {
        if (name == null) {
            return Optional.empty();
        }
        for (EntryType type : values()) {
            if (type.name().equals(name)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }
}
