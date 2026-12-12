package com.homebanking.movements.domain;

import java.util.Optional;

/** Ledger entry types of {@code LedgerEntryRecorded.v1} (docs/EVENTS.md) and the direction each one has. */
public enum EntryType {
    DEPOSIT(Direction.CREDIT, false),
    WITHDRAWAL(Direction.DEBIT, false),
    TRANSFER_OUT(Direction.DEBIT, true),
    TRANSFER_IN(Direction.CREDIT, true),
    TRANSFER_REVERSAL(Direction.CREDIT, true);

    private final Direction direction;
    private final boolean transfer;

    EntryType(Direction direction, boolean transfer) {
        this.direction = direction;
        this.transfer = transfer;
    }

    public Direction direction() {
        return direction;
    }

    /** @return {@code true} if the entry belongs to a transfer (its reference is the transferId) */
    public boolean isTransfer() {
        return transfer;
    }

    /** @return the type with exactly that code, or empty for null/unknown codes (case sensitive) */
    public static Optional<EntryType> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        for (EntryType type : values()) {
            if (type.name().equals(code)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }
}
