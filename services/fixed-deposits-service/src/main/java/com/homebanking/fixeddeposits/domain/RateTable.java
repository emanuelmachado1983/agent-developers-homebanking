package com.homebanking.fixeddeposits.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The bank's offer (D-010-02): offered terms, the annual rate (TNA, percent) per currency and term, and the minimum
 * amount per currency. The maximum is {@link Money#MAX_REQUESTED} for every currency. Plain values only: the
 * configuration is read elsewhere and passed in. A table that is incomplete or invalid is rejected on creation, so the
 * service does not start with it.
 * <p>
 * Interest (D-010-03): simple interest over a 365-day year, {@code principal x rate / 100 x termDays / 365},
 * computed with {@link BigDecimal} at full precision and rounded <em>once</em>, at the end, to scale 2 HALF_EVEN.
 */
public final class RateTable {

    public static final BigDecimal MAX_RATE = new BigDecimal("100.00");
    private static final BigDecimal DAYS_AND_PERCENT = new BigDecimal(36500); // 100 (percent) x 365 (days of a year)

    /** The result of valuing a deposit. */
    public record Quote(BigDecimal annualRate, Money interest, Money payoutAmount) {
    }

    private final List<Integer> terms;
    private final Map<Currency, Map<Integer, BigDecimal>> rates = new EnumMap<>(Currency.class);
    private final Map<Currency, Money> minimums = new EnumMap<>(Currency.class);

    /**
     * @param terms    offered terms in days (positive, no duplicates)
     * @param rates    TNA in percent per currency and term; every currency and offered term needs one
     * @param minimums minimum amount per currency; every currency needs one
     * @throws IllegalArgumentException if the table is incomplete or has an invalid value
     */
    public RateTable(List<Integer> terms, Map<Currency, Map<Integer, BigDecimal>> rates,
                     Map<Currency, BigDecimal> minimums) {
        Objects.requireNonNull(terms, "terms must not be null");
        Objects.requireNonNull(rates, "rates must not be null");
        Objects.requireNonNull(minimums, "minimums must not be null");
        if (terms.isEmpty()) {
            throw new IllegalArgumentException("at least one term must be offered");
        }
        List<Integer> sorted = new ArrayList<>();
        for (Integer term : terms) {
            if (term == null || term < 1) {
                throw new IllegalArgumentException("terms must be positive numbers of days");
            }
            if (sorted.contains(term)) {
                throw new IllegalArgumentException("duplicated term " + term);
            }
            sorted.add(term);
        }
        this.terms = List.copyOf(sorted);
        for (Currency currency : Currency.values()) {
            Map<Integer, BigDecimal> byTerm = rates.get(currency);
            if (byTerm == null) {
                throw new IllegalArgumentException("no rates for " + currency);
            }
            Map<Integer, BigDecimal> checked = new java.util.HashMap<>();
            for (Integer term : this.terms) {
                checked.put(term, checkedRate(currency, term, byTerm.get(term)));
            }
            this.rates.put(currency, Map.copyOf(checked));
            BigDecimal minimum = minimums.get(currency);
            if (minimum == null) {
                throw new IllegalArgumentException("no minimum amount for " + currency);
            }
            if (minimum.signum() <= 0 || minimum.stripTrailingZeros().scale() > Money.SCALE
                    || minimum.compareTo(Money.MAX_REQUESTED) > 0) {
                throw new IllegalArgumentException("invalid minimum amount for " + currency);
            }
            this.minimums.put(currency, Money.of(minimum, currency));
        }
    }

    private static BigDecimal checkedRate(Currency currency, Integer term, BigDecimal rate) {
        if (rate == null) {
            throw new IllegalArgumentException("no rate for " + currency + " and term " + term);
        }
        if (rate.signum() < 0 || rate.compareTo(MAX_RATE) > 0 || rate.stripTrailingZeros().scale() > Money.SCALE) {
            throw new IllegalArgumentException("invalid rate for " + currency + " and term " + term
                    + ": must be between 0 and 100.00 with at most 2 decimals");
        }
        return rate.setScale(Money.SCALE, Money.ROUNDING);
    }

    /** Offered terms, in the configured order. */
    public List<Integer> terms() {
        return terms;
    }

    public boolean offers(int termDays) {
        return terms.contains(termDays);
    }

    /** @return the annual rate (percent, scale 2) of the currency and term; the term must be offered */
    public BigDecimal annualRate(Currency currency, int termDays) {
        BigDecimal rate = rates.get(currency).get(termDays);
        if (rate == null) {
            throw new TermNotOfferedException();
        }
        return rate;
    }

    public Money minimum(Currency currency) {
        return minimums.get(currency);
    }

    /**
     * Values a deposit. Rules, in this order: term offered, amount at least the minimum, payout (capital + interest) at
     * most {@link Money#MAX_REQUESTED}.
     *
     * @throws TermNotOfferedException       the term is not offered
     * @throws AmountBelowMinimumException   under the minimum of the currency
     * @throws PayoutAboveMaximumException   capital + interest above the maximum
     */
    public Quote quote(Money principal, int termDays) {
        if (!offers(termDays)) {
            throw new TermNotOfferedException();
        }
        if (principal.isLessThan(minimum(principal.currency()))) {
            throw new AmountBelowMinimumException();
        }
        BigDecimal rate = annualRate(principal.currency(), termDays);
        Money interest = interest(principal, rate, termDays);
        Money payout = principal.plus(interest);
        if (payout.isGreaterThanMaximum()) {
            throw new PayoutAboveMaximumException();
        }
        return new Quote(rate, interest, payout);
    }

    /**
     * {@code principal x annualRate / 100 x termDays / 365}, rounded once to scale 2 HALF_EVEN. The product is exact
     * (BigDecimal), so the only rounding is the final division.
     */
    public static Money interest(Money principal, BigDecimal annualRate, int termDays) {
        BigDecimal exactNumerator = principal.amount().multiply(annualRate).multiply(BigDecimal.valueOf(termDays));
        return Money.of(exactNumerator.divide(DAYS_AND_PERCENT, Money.SCALE, Money.ROUNDING), principal.currency());
    }
}
