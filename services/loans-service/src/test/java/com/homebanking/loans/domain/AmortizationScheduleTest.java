package com.homebanking.loans.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.math.RoundingMode;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC-014 AC-014-03: French amortization, from the spec's formula and examples (not from the code). */
class AmortizationScheduleTest {

    private static AmortizationSchedule schedule(String principal, String rate, int months) {
        return AmortizationSchedule.compute(Money.of(new BigDecimal(principal), Currency.ARS), new BigDecimal(rate),
                months);
    }

    private static BigDecimal v(Money money) {
        return money.amount();
    }

    // AC-014-03
    @Test
    void example1_100000_12months_65percent_isExact() {
        AmortizationSchedule s = schedule("100000.00", "65.00", 12);

        assertThat(v(s.installmentAmount())).isEqualByComparingTo("11549.22");
        assertThat(s.rows()).hasSize(12);
        AmortizationSchedule.Row first = s.rows().getFirst();
        assertThat(v(first.interest())).isEqualByComparingTo("5416.67");
        assertThat(v(first.principal())).isEqualByComparingTo("6132.55");
        assertThat(v(first.balanceAfter())).isEqualByComparingTo("93867.45");
        assertThat(v(first.amount())).isEqualByComparingTo("11549.22");
        AmortizationSchedule.Row last = s.rows().getLast();
        assertThat(v(last.amount())).isEqualByComparingTo("11549.20");
        assertThat(v(last.interest())).isEqualByComparingTo("593.44");
        assertThat(v(last.principal())).isEqualByComparingTo("10955.76");
        assertThat(v(last.balanceAfter())).isEqualByComparingTo("0.00");
        assertThat(v(s.totalInterest())).isEqualByComparingTo("38590.62");
        assertThat(v(s.totalAmount())).isEqualByComparingTo("138590.62");
    }

    // AC-014-03
    @Test
    void example2_10000_6months_60percent_isExact() {
        AmortizationSchedule s = schedule("10000.00", "60.00", 6);

        assertThat(v(s.installmentAmount())).isEqualByComparingTo("1970.17");
        AmortizationSchedule.Row last = s.rows().getLast();
        assertThat(v(last.amount())).isEqualByComparingTo("1970.20");
        assertThat(v(last.interest())).isEqualByComparingTo("93.82");
        assertThat(v(last.principal())).isEqualByComparingTo("1876.38");
        assertThat(v(last.balanceAfter())).isEqualByComparingTo("0.00");
        assertThat(v(s.totalInterest())).isEqualByComparingTo("1821.05");
        assertThat(v(s.totalAmount())).isEqualByComparingTo("11821.05");
    }

    // AC-014-03: invariants for every term of the test table, several principals
    @ParameterizedTest
    @ValueSource(ints = {6, 12, 18, 24, 36})
    void invariants_holdForEveryTerm(int term) {
        String rate = switch (term) {
            case 6 -> "60.00";
            case 12 -> "65.00";
            case 18 -> "68.00";
            case 24 -> "70.00";
            default -> "75.00";
        };
        for (String principal : new String[]{"10000.00", "12345.67", "99999.99", "100000.00", "333333.33",
                "1000000.00"}) {
            AmortizationSchedule s = schedule(principal, rate, term);

            BigDecimal sumPrincipal = BigDecimal.ZERO;
            BigDecimal sumAmount = BigDecimal.ZERO;
            BigDecimal sumInterest = BigDecimal.ZERO;
            BigDecimal balance = new BigDecimal(principal);
            assertThat(s.rows()).hasSize(term);
            for (AmortizationSchedule.Row row : s.rows()) {
                sumPrincipal = sumPrincipal.add(v(row.principal()));
                sumAmount = sumAmount.add(v(row.amount()));
                sumInterest = sumInterest.add(v(row.interest()));
                assertThat(v(row.amount())).isEqualByComparingTo(v(row.principal()).add(v(row.interest())));
                balance = balance.subtract(v(row.principal()));
                assertThat(v(row.balanceAfter())).isEqualByComparingTo(balance);
                assertThat(v(row.amount()).scale()).isEqualTo(2);
            }
            assertThat(sumPrincipal).as("%s over %d", principal, term).isEqualByComparingTo(principal);
            assertThat(v(s.rows().getLast().balanceAfter())).isEqualByComparingTo("0.00");
            assertThat(sumAmount).isEqualByComparingTo(v(s.totalAmount()));
            assertThat(sumInterest).isEqualByComparingTo(v(s.totalInterest()));
            assertThat(v(s.totalAmount())).isEqualByComparingTo(new BigDecimal(principal).add(v(s.totalInterest())));
            // the first n-1 installments are all the French installment; the last differs by a few cents at most
            for (int k = 0; k < term - 1; k++) {
                assertThat(v(s.rows().get(k).amount())).isEqualByComparingTo(v(s.installmentAmount()));
            }
            assertThat(v(s.rows().getLast().amount()).subtract(v(s.installmentAmount())).abs())
                    .isLessThan(new BigDecimal("1.00"));
        }
    }

    // AC-014-03: exact ties. With 60.00 the monthly rate is exactly 0.05, so 10000.10 x 0.05 = 500.005 and
    // 10000.30 x 0.05 = 500.015 are exact half-cent ties: HALF_EVEN gives 500.00 and 500.02. A double (0.05 has no
    // exact binary form) or a HALF_UP rounding gives 500.01 for the first one.
    @Test
    void interestTies_roundHalfEven_exactly() {
        assertThat(v(schedule("10000.10", "60.00", 6).rows().getFirst().interest())).isEqualByComparingTo("500.00");
        assertThat(v(schedule("10000.30", "60.00", 6).rows().getFirst().interest())).isEqualByComparingTo("500.02");
    }

    // AC-014-03: the installment is rounded once from the exact value (DECIMAL128), never from a double
    @Test
    void installment_isTheExactFormulaRoundedOnce() {
        for (int term : new int[]{6, 12, 18, 24, 36}) {
            for (String rate : new String[]{"60.00", "65.00", "75.00", "33.33", "12.34", "0.01", "200.00"}) {
                for (String principal : new String[]{"10000.00", "12345.67", "777777.77", "1000000.00"}) {
                    BigDecimal expected = exactInstallment(new BigDecimal(principal), new BigDecimal(rate), term);

                    assertThat(v(schedule(principal, rate, term).installmentAmount()))
                            .as("%s at %s over %d", principal, rate, term).isEqualByComparingTo(expected);
                }
            }
        }
    }

    private static BigDecimal exactInstallment(BigDecimal p, BigDecimal annual, int n) {
        java.math.MathContext mc = java.math.MathContext.DECIMAL128;
        BigDecimal i = annual.divide(new BigDecimal(1200), mc);
        BigDecimal growth = BigDecimal.ONE.add(i, mc).pow(n, mc);
        return p.multiply(i, mc).multiply(growth, mc).divide(growth.subtract(BigDecimal.ONE, mc), mc)
                .setScale(2, RoundingMode.HALF_EVEN);
    }

    // AC-014-03: the schedule never uses elapsed time, only months (same result whatever the day length)
    @Test
    void sameInputGivesTheSameSchedule() {
        AmortizationSchedule a = schedule("50000.00", "70.00", 24);
        AmortizationSchedule b = schedule("50000.00", "70.00", 24);

        assertThat(a.rows()).isEqualTo(b.rows());
    }

    // AC-014-03: rates must be above 0 (no zero-rate loans)
    @Test
    void zeroRate_isRejected() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> schedule("10000.00", "0.00", 6))
                .isInstanceOf(RuntimeException.class);
    }
}
