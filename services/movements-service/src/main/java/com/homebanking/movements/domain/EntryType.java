package com.homebanking.movements.domain;

import java.util.Optional;

/** Ledger entry types of {@code LedgerEntryRecorded.v1} (docs/EVENTS.md) and the direction each one has. */
public enum EntryType {
    DEPOSIT(Direction.CREDIT, false, false),
    WITHDRAWAL(Direction.DEBIT, false, false),
    TRANSFER_OUT(Direction.DEBIT, true, false),
    TRANSFER_IN(Direction.CREDIT, true, false),
    TRANSFER_REVERSAL(Direction.CREDIT, true, false),
    FIXED_DEPOSIT_DEBIT(Direction.DEBIT, false, true),
    FIXED_DEPOSIT_PAYOUT(Direction.CREDIT, false, true);

    private final Direction direction;
    private final boolean transfer;
    private final boolean fixedDeposit;

    EntryType(Direction direction, boolean transfer, boolean fixedDeposit) {
        this.fixedDeposit = fixedDeposit;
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

    /** @return {@code true} if the entry belongs to a fixed deposit (its reference is the fixed deposit id, SPEC-010) */
    public boolean isFixedDeposit() {
        return fixedDeposit;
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
