package com.homebanking.movements.domain;

import java.util.Optional;

/** Ledger entry types of {@code LedgerEntryRecorded.v1} (docs/EVENTS.md) and the direction each one has. */
public enum EntryType {
    DEPOSIT(Direction.CREDIT, false, false, false, false, false),
    WITHDRAWAL(Direction.DEBIT, false, false, false, false, false),
    TRANSFER_OUT(Direction.DEBIT, true, false, false, false, false),
    TRANSFER_IN(Direction.CREDIT, true, false, false, false, false),
    TRANSFER_REVERSAL(Direction.CREDIT, true, false, false, false, false),
    FIXED_DEPOSIT_DEBIT(Direction.DEBIT, false, true, false, false, false),
    FIXED_DEPOSIT_PAYOUT(Direction.CREDIT, false, true, false, false, false),
    PAYMENT_DEBIT(Direction.DEBIT, false, false, true, false, false),
    LOAN_DISBURSEMENT(Direction.CREDIT, false, false, false, true, false),
    LOAN_INSTALLMENT(Direction.DEBIT, false, false, false, true, false),
    CARD_PAYMENT(Direction.DEBIT, false, false, false, false, true);

    private final Direction direction;
    private final boolean transfer;
    private final boolean fixedDeposit;
    private final boolean payment;
    private final boolean loan;
    private final boolean cardPayment;

    EntryType(Direction direction, boolean transfer, boolean fixedDeposit, boolean payment,
              boolean loan, boolean cardPayment) {
        this.cardPayment = cardPayment;
        this.loan = loan;
        this.payment = payment;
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

    /** @return {@code true} if the entry belongs to a loan (its reference is the loan id, SPEC-014) */
    public boolean isLoan() {
        return loan;
    }

    /** @return {@code true} if the entry is a credit card payment (its reference is the card payment id, SPEC-016) */
    public boolean isCardPayment() {
        return cardPayment;
    }

    /** @return {@code true} if the entry belongs to a bill payment (its reference is the payment id, SPEC-012) */
    public boolean isPayment() {
        return payment;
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
