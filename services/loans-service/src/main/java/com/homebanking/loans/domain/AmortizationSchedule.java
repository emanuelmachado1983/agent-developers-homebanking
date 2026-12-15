package com.homebanking.loans.domain;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.List;

/**
 * French amortization (D-014-02): equal monthly installments, the last one absorbing the rounding.
 * <p>
 * Monthly rate {@code i = annualRate / 1200}; {@code installment = P x i x (1+i)^n / ((1+i)^n - 1)} computed with
 * {@link BigDecimal} and {@link MathContext#DECIMAL128} (never {@code double}) and rounded <em>once</em> to scale 2
 * HALF_EVEN. For {@code k = 1..n}: {@code interest_k = round(balance_(k-1) x i)}; for {@code k < n}
 * {@code principal_k = installment - interest_k}; for {@code k = n} {@code principal_n = balance_(n-1)} and
 * {@code amount_n = principal_n + interest_n}. {@code balance_n} is exactly {@code 0.00}.
 */
public final class AmortizationSchedule {

    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal MONTHS_AND_PERCENT = new BigDecimal(1200);

    /** One row of the schedule (frozen when the loan is created). */
    public record Row(int number, Money amount, Money principal, Money interest, Money balanceAfter) {
    }

    private final Money installmentAmount;
    private final List<Row> rows;
    private final Money totalInterest;
    private final Money totalAmount;

    private AmortizationSchedule(Money installmentAmount, List<Row> rows, Money totalInterest, Money totalAmount) {
        this.installmentAmount = installmentAmount;
        this.rows = List.copyOf(rows);
        this.totalInterest = totalInterest;
        this.totalAmount = totalAmount;
    }

    /**
     * @param principal  the amount lent (positive)
     * @param annualRate TNA in percent, above 0
     * @param months     number of installments, at least 1
     */
    public static AmortizationSchedule compute(Money principal, BigDecimal annualRate, int months) {
        if (!principal.isPositive() || annualRate.signum() <= 0 || months < 1) {
            throw new IllegalArgumentException("principal, rate and months must be positive");
        }
        Currency currency = principal.currency();
        BigDecimal monthlyRate = annualRate.divide(MONTHS_AND_PERCENT, MC);
        BigDecimal growth = BigDecimal.ONE.add(monthlyRate, MC).pow(months, MC);
        BigDecimal exactInstallment = principal.amount().multiply(monthlyRate, MC).multiply(growth, MC)
                .divide(growth.subtract(BigDecimal.ONE, MC), MC);
        Money installment = Money.rounded(exactInstallment, currency);

        List<Row> rows = new ArrayList<>();
        Money balance = principal;
        Money totalInterest = Money.zero(currency);
        Money totalAmount = Money.zero(currency);
        for (int k = 1; k <= months; k++) {
            Money interest = Money.rounded(balance.amount().multiply(monthlyRate, MC), currency);
            Money principalPart;
            Money amount;
            if (k < months) {
                principalPart = installment.minus(interest);
                amount = installment;
            } else {
                principalPart = balance;
                amount = principalPart.plus(interest);
            }
            balance = balance.minus(principalPart);
            rows.add(new Row(k, amount, principalPart, interest, balance));
            totalInterest = totalInterest.plus(interest);
            totalAmount = totalAmount.plus(amount);
        }
        return new AmortizationSchedule(installment, rows, totalInterest, totalAmount);
    }

    /** The French installment (the last row may differ by a few cents). */
    public Money installmentAmount() {
        return installmentAmount;
    }

    public List<Row> rows() {
        return rows;
    }

    public Money totalInterest() {
        return totalInterest;
    }

    /** {@code principal + totalInterest}. */
    public Money totalAmount() {
        return totalAmount;
    }
}
