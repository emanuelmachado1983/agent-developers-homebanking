package com.homebanking.movements.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * One ledger entry of accounts-service as the owner sees it. Immutable. {@code direction} is derived from
 * {@code entryType}. For transfer entries the {@code reference} is the transferId (a UUID).
 */
public record Movement(UUID entryId, String accountNumber, UUID ownerId, EntryType entryType, Money amount,
                       Money balanceAfter, String description, String reference, Instant recordedAt) {

    /** @throws InvalidMovementDataException if the data breaks a rule (the message never contains values) */
    public Movement {
        require(entryId != null, "entryId");
        require(accountNumber != null && !accountNumber.isBlank(), "accountNumber");
        require(ownerId != null, "ownerId");
        require(entryType != null, "entryType");
        require(amount != null, "amount");
        require(balanceAfter != null, "balanceAfter");
        require(recordedAt != null, "recordedAt");
        if (!amount.isPositive()) {
            throw new InvalidMovementDataException("Invalid movement: amount must be greater than 0");
        }
        if (amount.currency() != balanceAfter.currency()) {
            throw new InvalidMovementDataException("Invalid movement: amount and balanceAfter differ in currency");
        }
        if (entryType.isFixedDeposit()) {
            if (reference == null) {
                throw new InvalidMovementDataException("Invalid movement: a fixed deposit entry needs a reference");
            }
            try {
                UUID.fromString(reference);
            } catch (IllegalArgumentException e) {
                throw new InvalidMovementDataException("Invalid movement: the reference is not a fixedDepositId");
            }
        }
        if (entryType.isPayment()) {
            if (reference == null) {
                throw new InvalidMovementDataException("Invalid movement: a payment entry needs a reference");
            }
            try {
                UUID.fromString(reference);
            } catch (IllegalArgumentException e) {
                throw new InvalidMovementDataException("Invalid movement: the reference is not a paymentId");
            }
        }
        if (entryType.isLoan()) {
            if (reference == null) {
                throw new InvalidMovementDataException("Invalid movement: a loan entry needs a reference");
            }
            try {
                UUID.fromString(reference);
            } catch (IllegalArgumentException e) {
                throw new InvalidMovementDataException("Invalid movement: the reference is not a loanId");
            }
        }
        if (entryType.isCardPayment()) {
            if (reference == null) {
                throw new InvalidMovementDataException("Invalid movement: a card payment entry needs a reference");
            }
            try {
                UUID.fromString(reference);
            } catch (IllegalArgumentException e) {
                throw new InvalidMovementDataException("Invalid movement: the reference is not a cardPaymentId");
            }
        }
        if (entryType.isTransfer()) {
            if (reference == null) {
                throw new InvalidMovementDataException("Invalid movement: a transfer entry needs a reference");
            }
            try {
                UUID.fromString(reference);
            } catch (IllegalArgumentException e) {
                throw new InvalidMovementDataException("Invalid movement: the reference is not a transferId");
            }
        }
    }

    private static void require(boolean ok, String field) {
        if (!ok) {
            throw new InvalidMovementDataException("Invalid movement: required field '" + field + "' is missing");
        }
    }

    public Direction direction() {
        return entryType.direction();
    }

    /** @return the transferId for transfer entries, {@code null} for deposits and withdrawals */
    public UUID transferId() {
        return entryType.isTransfer() ? UUID.fromString(reference) : null;
    }

    /** @return the fixed deposit id for {@code FIXED_DEPOSIT_*} entries, {@code null} otherwise (SPEC-010) */
    public UUID fixedDepositId() {
        return entryType.isFixedDeposit() ? UUID.fromString(reference) : null;
    }

    /** @return the payment id for {@code PAYMENT_DEBIT} entries, {@code null} otherwise (SPEC-012) */
    public UUID paymentId() {
        return entryType.isPayment() ? UUID.fromString(reference) : null;
    }

    /** @return the loan id for {@code LOAN_*} entries, {@code null} otherwise (SPEC-014) */
    public UUID loanId() {
        return entryType.isLoan() ? UUID.fromString(reference) : null;
    }

    /** @return the card payment id for {@code CARD_PAYMENT} entries, {@code null} otherwise (SPEC-016) */
    public UUID cardPaymentId() {
        return entryType.isCardPayment() ? UUID.fromString(reference) : null;
    }
}
