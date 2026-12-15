package com.homebanking.loans.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The bank's offer (D-014-01): offered terms in months, the annual rate (TNA, percent) per term, and the amount limits.
 * ARS only. Plain values: the configuration is read elsewhere and passed in. A table that is incomplete or invalid is
 * rejected on creation, so the service does not start with it.
 */
public final class LoanOffer {

    /** Rates are in {@code (0, 200.00]} with at most 2 decimals. */
    public static final BigDecimal MAX_RATE = new BigDecimal("200.00");

    private final List<Integer> terms;
    private final Map<Integer, BigDecimal> rates;
    private final Money minimum;
    private final Money maximum;

    /**
     * @throws IllegalArgumentException a term without rate, a rate that is not in (0, 200.00] or has more than 2
     *                                  decimals, a minimum that is not positive or is above the maximum, a maximum above
     *                                  {@code 1000000.00}, no terms, a duplicated or non-positive term
     */
    public LoanOffer(List<Integer> terms, Map<Integer, BigDecimal> rates, BigDecimal minimum, BigDecimal maximum) {
        Objects.requireNonNull(terms, "terms must not be null");
        Objects.requireNonNull(rates, "rates must not be null");
        if (terms.isEmpty()) {
            throw new IllegalArgumentException("at least one term must be offered");
        }
        List<Integer> checkedTerms = new ArrayList<>();
        Map<Integer, BigDecimal> checkedRates = new HashMap<>();
        for (Integer term : terms) {
            if (term == null || term < 1) {
                throw new IllegalArgumentException("terms must be positive numbers of months");
            }
            if (checkedTerms.contains(term)) {
                throw new IllegalArgumentException("duplicated term " + term);
            }
            checkedTerms.add(term);
            checkedRates.put(term, checkedRate(term, rates.get(term)));
        }
        this.terms = List.copyOf(checkedTerms);
        this.rates = Map.copyOf(checkedRates);
        if (minimum == null || maximum == null) {
            throw new IllegalArgumentException("minimum-amount and maximum-amount are required");
        }
        if (minimum.signum() <= 0 || minimum.stripTrailingZeros().scale() > Money.SCALE) {
            throw new IllegalArgumentException("invalid minimum amount");
        }
        if (maximum.signum() <= 0 || maximum.stripTrailingZeros().scale() > Money.SCALE
                || maximum.compareTo(Money.MAX_REQUESTED) > 0) {
            throw new IllegalArgumentException("invalid maximum amount: it can't be above 1000000.00");
        }
        if (minimum.compareTo(maximum) > 0) {
            throw new IllegalArgumentException("minimum amount is above the maximum");
        }
        this.minimum = Money.of(minimum, Currency.ARS);
        this.maximum = Money.of(maximum, Currency.ARS);
    }

    private static BigDecimal checkedRate(Integer term, BigDecimal rate) {
        if (rate == null) {
            throw new IllegalArgumentException("no rate for term " + term);
        }
        if (rate.signum() <= 0 || rate.compareTo(MAX_RATE) > 0 || rate.stripTrailingZeros().scale() > Money.SCALE) {
            throw new IllegalArgumentException("invalid rate for term " + term
                    + ": must be above 0 and at most 200.00 with at most 2 decimals");
        }
        return rate.setScale(Money.SCALE, Money.ROUNDING);
    }

    /** Offered terms, in the configured order. */
    public List<Integer> terms() {
        return terms;
    }

    public boolean offers(int termMonths) {
        return terms.contains(termMonths);
    }

    /** @return the annual rate (percent, scale 2) of the term */
    public BigDecimal annualRate(int termMonths) {
        BigDecimal rate = rates.get(termMonths);
        if (rate == null) {
            throw new TermNotOfferedException();
        }
        return rate;
    }

    public Money minimum() {
        return minimum;
    }

    public Money maximum() {
        return maximum;
    }

    /**
     * The rules of the amount and the term, in this order: term offered, at least the minimum, at most the maximum.
     *
     * @return the annual rate of the term
     */
    public BigDecimal check(Money principal, int termMonths) {
        BigDecimal rate = annualRate(termMonths);
        if (principal.isLessThan(minimum)) {
            throw new AmountBelowMinimumException();
        }
        if (maximum.isLessThan(principal)) {
            throw new AmountAboveMaximumException();
        }
        return rate;
    }
}
