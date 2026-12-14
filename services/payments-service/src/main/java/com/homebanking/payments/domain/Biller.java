package com.homebanking.payments.domain;

import java.util.Objects;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * A biller of the catalog (D-012-01): the only currency it accepts and the pattern the <em>whole</em> customer
 * reference must match. Matching uses {@code java.util.regex} (JDK). An invalid biller cannot be built.
 */
public final class Biller {

    /** Longest customer reference a payment accepts (and a bound for the ledger description). */
    public static final int MAX_REFERENCE_LENGTH = 30;
    static final int MAX_NAME_LENGTH = 60;
    private static final Pattern ID = Pattern.compile("[a-z0-9-]{3,40}");

    private final String id;
    private final String name;
    private final BillerCategory category;
    private final Currency currency;
    private final String referencePattern;
    private final Pattern compiled;

    /** @throws IllegalArgumentException if any field breaks its rule or the pattern does not compile */
    public Biller(String id, String name, BillerCategory category, Currency currency, String referencePattern) {
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("biller id must match [a-z0-9-]{3,40}");
        }
        if (name == null || name.isBlank() || name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("biller " + id + ": name must have 1 to " + MAX_NAME_LENGTH
                    + " characters");
        }
        if (category == null) {
            throw new IllegalArgumentException("biller " + id + ": category is required");
        }
        if (currency == null) {
            throw new IllegalArgumentException("biller " + id + ": currency is required");
        }
        if (referencePattern == null || referencePattern.isEmpty()) {
            throw new IllegalArgumentException("biller " + id + ": reference-pattern is required");
        }
        try {
            this.compiled = Pattern.compile(referencePattern);
        } catch (PatternSyntaxException e) {
            throw new IllegalArgumentException("biller " + id + ": reference-pattern does not compile");
        }
        this.id = id;
        this.name = name;
        this.category = category;
        this.currency = currency;
        this.referencePattern = referencePattern;
    }

    /**
     * Checks a payment against this biller: the account's currency must be the biller's and the (already trimmed)
     * reference must match the pattern entirely.
     *
     * @throws CurrencyMismatchException         the currencies differ
     * @throws InvalidCustomerReferenceException the reference does not match
     */
    public void validatePayment(Currency accountCurrency, String customerReference) {
        if (currency != accountCurrency) {
            throw new CurrencyMismatchException();
        }
        if (customerReference == null || !compiled.matcher(customerReference).matches()) {
            throw new InvalidCustomerReferenceException();
        }
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    public BillerCategory category() {
        return category;
    }

    public Currency currency() {
        return currency;
    }

    public String referencePattern() {
        return referencePattern;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Biller other && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
