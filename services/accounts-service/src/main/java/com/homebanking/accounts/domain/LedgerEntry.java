package com.homebanking.accounts.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * An immutable movement of an account. {@code amount > 0}; {@code balanceAfter} is the account balance right after
 * this entry. {@code description} is optional (at most {@value #DESCRIPTION_MAX_LENGTH} characters);
 * {@code reference} is the id of the business operation (e.g. the sagaId), null for deposits/withdrawals.
 */
public record LedgerEntry(UUID id, String accountNumber, EntryType entryType, Money amount, Money balanceAfter,
                          String description, String reference, Instant recordedAt) {

    public static final int DESCRIPTION_MAX_LENGTH = 140;

    public LedgerEntry {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(accountNumber, "accountNumber must not be null");
        Objects.requireNonNull(entryType, "entryType must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(balanceAfter, "balanceAfter must not be null");
        Objects.requireNonNull(recordedAt, "recordedAt must not be null");
        if (!amount.isPositive()) {
            throw new InvalidAmountException("must be greater than 0");
        }
        if (!amount.hasSameCurrency(balanceAfter)) {
            throw new CurrencyMismatchException();
        }
        validateDescription(description);
    }

    /** @throws InvalidEntryException if the description is longer than {@value #DESCRIPTION_MAX_LENGTH} characters */
    public static void validateDescription(String description) {
        if (description != null && description.length() > DESCRIPTION_MAX_LENGTH) {
            throw new InvalidEntryException("description",
                    "size must be at most " + DESCRIPTION_MAX_LENGTH + " characters");
        }
    }
}
