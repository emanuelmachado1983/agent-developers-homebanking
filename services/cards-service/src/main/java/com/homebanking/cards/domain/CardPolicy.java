package com.homebanking.cards.domain;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * The card product and its financial rules (SPEC-016): limit, installment options, financing rate, minimum payment,
 * cycle and day length. Plain values: the configuration is read elsewhere and passed in; an invalid one is rejected on
 * creation so the service does not start with it. Interest, minimum payment and installment split live here.
 */
public final class CardPolicy {

    public static final BigDecimal MAX_FINANCING_RATE = new BigDecimal("200.00");
    public static final int MAX_INSTALLMENTS = 24;
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal MONTHS_PERCENT = new BigDecimal("1200");

    private final Money creditLimit;
    private final List<Integer> installmentOptions;
    private final BigDecimal financingRate;
    private final BigDecimal minimumPaymentPercent;
    private final Money minimumPaymentFloor;
    private final int cycleDays;
    private final int dueDays;
    private final Duration dayLength;

    /**
     * @throws IllegalArgumentException limit not in (0, 1000000.00] or with more than 2 decimals; options without 1,
     *         repeated or outside 1..24; rate not in (0, 200.00] or with more than 2 decimals; minimum percent not in
     *         (0, 100.00]; negative floor; cycle-days or due-days not positive or due-days not below cycle-days;
     *         non-positive day length
     */
    public CardPolicy(BigDecimal creditLimit, List<Integer> installmentOptions, BigDecimal financingRate,
                      BigDecimal minimumPaymentPercent, BigDecimal minimumPaymentFloor, int cycleDays, int dueDays,
                      Duration dayLength) {
        if (creditLimit == null || creditLimit.signum() <= 0 || creditLimit.stripTrailingZeros().scale() > Money.SCALE
                || creditLimit.compareTo(Money.MAX_REQUESTED) > 0) {
            throw new IllegalArgumentException(
                    "cards configuration: credit-limit must be above 0 and at most 1000000.00 with at most 2 decimals");
        }
        if (installmentOptions == null || !installmentOptions.contains(1)) {
            throw new IllegalArgumentException("cards configuration: installment-options must contain 1");
        }
        List<Integer> checked = new ArrayList<>();
        for (Integer option : installmentOptions) {
            if (option == null || option < 1 || option > MAX_INSTALLMENTS) {
                throw new IllegalArgumentException("cards configuration: each installment option must be 1 to 24");
            }
            if (checked.contains(option)) {
                throw new IllegalArgumentException("cards configuration: repeated installment option " + option);
            }
            checked.add(option);
        }
        if (financingRate == null || financingRate.signum() <= 0 || financingRate.compareTo(MAX_FINANCING_RATE) > 0
                || financingRate.stripTrailingZeros().scale() > Money.SCALE) {
            throw new IllegalArgumentException(
                    "cards configuration: financing-rate must be above 0 and at most 200.00 with at most 2 decimals");
        }
        if (minimumPaymentPercent == null || minimumPaymentPercent.signum() <= 0
                || minimumPaymentPercent.compareTo(HUNDRED) > 0) {
            throw new IllegalArgumentException(
                    "cards configuration: minimum-payment-percent must be above 0 and at most 100.00");
        }
        if (minimumPaymentFloor == null || minimumPaymentFloor.signum() < 0
                || minimumPaymentFloor.stripTrailingZeros().scale() > Money.SCALE) {
            throw new IllegalArgumentException(
                    "cards configuration: minimum-payment-floor must not be negative, at most 2 decimals");
        }
        if (cycleDays < 1) {
            throw new IllegalArgumentException("cards configuration: cycle-days must be greater than 0");
        }
        if (dueDays < 1 || dueDays >= cycleDays) {
            throw new IllegalArgumentException(
                    "cards configuration: due-days must be greater than 0 and lower than cycle-days");
        }
        if (dayLength == null || dayLength.isZero() || dayLength.isNegative()) {
            throw new IllegalArgumentException("cards configuration: day-length must be greater than 0");
        }
        this.creditLimit = Money.ars(creditLimit);
        this.installmentOptions = List.copyOf(checked);
        this.financingRate = financingRate.setScale(Money.SCALE, Money.ROUNDING);
        this.minimumPaymentPercent = minimumPaymentPercent;
        this.minimumPaymentFloor = Money.ars(minimumPaymentFloor);
        this.cycleDays = cycleDays;
        this.dueDays = dueDays;
        this.dayLength = dayLength;
    }

    public Money creditLimit() {
        return creditLimit;
    }

    public List<Integer> installmentOptions() {
        return installmentOptions;
    }

    public boolean offersInstallments(int installments) {
        return installmentOptions.contains(installments);
    }

    public BigDecimal financingRate() {
        return financingRate;
    }

    public int cycleDays() {
        return cycleDays;
    }

    public int dueDays() {
        return dueDays;
    }

    public Duration dayLength() {
        return dayLength;
    }

    /** {@code issuedAt + number x cycle-days x day-length}. */
    public Instant closingAt(Instant issuedAt, int number) {
        return issuedAt.plus(dayLength.multipliedBy((long) number * cycleDays));
    }

    /** {@code closingAt + due-days x day-length}. */
    public Instant dueAt(Instant closingAt) {
        return closingAt.plus(dayLength.multipliedBy(dueDays));
    }

    /**
     * Financing interest of one month on the balance left unpaid at the due date (D-016-04):
     * {@code round(unpaid x rate / 1200)}, DECIMAL128, scale 2, HALF_EVEN.
     */
    public Money interest(Money unpaidAtDue) {
        BigDecimal exact = unpaidAtDue.amount().multiply(financingRate, MathContext.DECIMAL128)
                .divide(MONTHS_PERCENT, MathContext.DECIMAL128);
        return Money.rounded(exact, Currency.ARS);
    }

    /**
     * {@code 0.00} if the balance is zero; otherwise {@code min(total, max(round(total x percent / 100), floor))}.
     */
    public Money minimumPayment(Money totalBalance) {
        if (totalBalance.isZero()) {
            return Money.zero(Currency.ARS);
        }
        BigDecimal exact = totalBalance.amount().multiply(minimumPaymentPercent, MathContext.DECIMAL128)
                .divide(HUNDRED, MathContext.DECIMAL128);
        Money percent = Money.rounded(exact, Currency.ARS);
        return totalBalance.min(percent.max(minimumPaymentFloor));
    }

    /**
     * Installment split (D-016-02): {@code share = round(amount / n)}; installments 1..n-1 are the share, the last
     * absorbs the rounding. The sum is always the amount.
     */
    public List<Money> split(Money amount, int installments) {
        BigDecimal share = amount.amount().divide(BigDecimal.valueOf(installments), Money.SCALE, Money.ROUNDING);
        List<Money> parts = new ArrayList<>();
        Money sumOfShares = Money.zero(Currency.ARS);
        for (int i = 1; i < installments; i++) {
            Money part = Money.ars(share);
            parts.add(part);
            sumOfShares = sumOfShares.plus(part);
        }
        parts.add(amount.minus(sumOfShares));
        return List.copyOf(parts);
    }
}
