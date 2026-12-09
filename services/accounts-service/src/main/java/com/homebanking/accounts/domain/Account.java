package com.homebanking.accounts.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A bank account. The balance only changes through {@link #credit} and {@link #debit}, which return the ledger entry
 * of the movement, so {@code balance == Σ credits − Σ debits} and the latest entry's {@code balanceAfter == balance}.
 * The balance is never negative (no overdraft).
 * <p>
 * Callers must hold a pessimistic write lock on the account (loaded with it) before calling {@code credit}/{@code debit}.
 */
public final class Account {

    public static final Pattern ACCOUNT_NUMBER_FORMAT = Pattern.compile("^[0-9]{10}$");

    /** Internal id (persistence), never exposed. Null for an account not yet saved. */
    private final Long id;
    private final String accountNumber;
    private final UUID ownerId;
    private final AccountType type;
    private final Currency currency;
    private Money balance;
    private final AccountStatus status;
    private final Instant openedAt;

    public Account(Long id, String accountNumber, UUID ownerId, AccountType type, Currency currency, Money balance,
                   AccountStatus status, Instant openedAt) {
        Objects.requireNonNull(accountNumber, "accountNumber must not be null");
        if (!ACCOUNT_NUMBER_FORMAT.matcher(accountNumber).matches()) {
            throw new IllegalArgumentException("accountNumber must have 10 digits");
        }
        this.id = id;
        this.accountNumber = accountNumber;
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId must not be null");
        this.type = Objects.requireNonNull(type, "type must not be null");
        this.currency = Objects.requireNonNull(currency, "currency must not be null");
        this.balance = Objects.requireNonNull(balance, "balance must not be null");
        if (balance.currency() != currency) {
            throw new CurrencyMismatchException();
        }
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.openedAt = Objects.requireNonNull(openedAt, "openedAt must not be null");
    }

    /** A new account: balance {@code 0.00}, {@code ACTIVE}. */
    public static Account open(String accountNumber, UUID ownerId, AccountType type, Currency currency,
                               Instant openedAt) {
        return new Account(null, accountNumber, ownerId, type, currency, Money.zero(currency), AccountStatus.ACTIVE,
                openedAt);
    }

    public boolean isOwnedBy(UUID userId) {
        return ownerId.equals(userId);
    }

    /**
     * Adds money to the account.
     *
     * @throws InvalidEntryException     if {@code entryType} is not a credit type
     * @throws CurrencyMismatchException if the amount is in another currency
     */
    public LedgerEntry credit(Money amount, EntryType entryType, String description, String reference,
                              UUID entryId, Instant recordedAt) {
        requireDirection(entryType, true);
        requireSameCurrency(amount);
        LedgerEntry.validateDescription(description);
        Money newBalance = balance.add(amount);
        LedgerEntry entry = new LedgerEntry(entryId, accountNumber, entryType, amount, newBalance, description,
                reference, recordedAt);
        balance = newBalance;
        return entry;
    }

    /**
     * Takes money from the account. Rules in this order: currency, then funds.
     *
     * @throws InvalidEntryException      if {@code entryType} is not a debit type
     * @throws CurrencyMismatchException  if the amount is in another currency
     * @throws InsufficientFundsException if the amount is above the balance
     */
    public LedgerEntry debit(Money amount, EntryType entryType, String description, String reference,
                             UUID entryId, Instant recordedAt) {
        requireDirection(entryType, false);
        requireSameCurrency(amount);
        LedgerEntry.validateDescription(description);
        if (amount.isGreaterThan(balance)) {
            throw new InsufficientFundsException(accountNumber);
        }
        Money newBalance = balance.subtract(amount);
        LedgerEntry entry = new LedgerEntry(entryId, accountNumber, entryType, amount, newBalance, description,
                reference, recordedAt);
        balance = newBalance;
        return entry;
    }

    private static void requireDirection(EntryType entryType, boolean credit) {
        Objects.requireNonNull(entryType, "entryType must not be null");
        if (entryType.isCredit() != credit) {
            throw new InvalidEntryException("entryType", "must be a " + (credit ? "credit" : "debit") + " type");
        }
    }

    private void requireSameCurrency(Money amount) {
        Objects.requireNonNull(amount, "amount must not be null");
        if (amount.currency() != currency) {
            throw new CurrencyMismatchException();
        }
    }

    public Long id() {
        return id;
    }

    public String accountNumber() {
        return accountNumber;
    }

    public UUID ownerId() {
        return ownerId;
    }

    public AccountType type() {
        return type;
    }

    public Currency currency() {
        return currency;
    }

    public Money balance() {
        return balance;
    }

    public AccountStatus status() {
        return status;
    }

    public Instant openedAt() {
        return openedAt;
    }
}
