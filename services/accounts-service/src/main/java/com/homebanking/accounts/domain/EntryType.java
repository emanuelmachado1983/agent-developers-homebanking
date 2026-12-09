package com.homebanking.accounts.domain;

import java.util.Optional;

/**
 * Ledger entry types. Credits: {@code DEPOSIT}, {@code TRANSFER_IN}, {@code TRANSFER_REVERSAL}.
 * Debits: {@code WITHDRAWAL}, {@code TRANSFER_OUT}.
 */
public enum EntryType {
    DEPOSIT(true),
    WITHDRAWAL(false),
    TRANSFER_OUT(false),
    TRANSFER_IN(true),
    TRANSFER_REVERSAL(true);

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
