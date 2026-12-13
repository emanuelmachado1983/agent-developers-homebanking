package com.homebanking.fixeddeposits.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RateTableTest {

    static final List<Integer> TERMS = List.of(30, 60, 90, 180, 365);

    static Map<Currency, Map<Integer, BigDecimal>> rates() {
        Map<Currency, Map<Integer, BigDecimal>> rates = new EnumMap<>(Currency.class);
        rates.put(Currency.ARS, Map.of(30, bd("29.00"), 60, bd("30.00"), 90, bd("31.00"), 180, bd("32.00"),
                365, bd("33.00")));
        rates.put(Currency.USD, Map.of(30, bd("0.50"), 60, bd("0.75"), 90, bd("1.00"), 180, bd("1.25"),
                365, bd("1.50")));
        return rates;
    }

    static Map<Currency, BigDecimal> minimums() {
        return new EnumMap<>(Map.of(Currency.ARS, bd("1000.00"), Currency.USD, bd("100.00")));
    }

    static RateTable table() {
        return new RateTable(TERMS, rates(), minimums());
    }

    static BigDecimal bd(String s) {
        return new BigDecimal(s);
    }

    static Money ars(String amount) {
        return Money.of(bd(amount), Currency.ARS);
    }

    // ------------------------------------------------------------------ AC-010-06

    // AC-010-06
    @Test
    void interest_specExampleArs_is2383_56() {
        RateTable.Quote quote = table().quote(ars("100000.00"), 30);

        assertThat(quote.annualRate()).isEqualByComparingTo("29.00");
        assertThat(quote.interest().amount().toPlainString()).isEqualTo("2383.56");
        assertThat(quote.payoutAmount().amount().toPlainString()).isEqualTo("102383.56");
    }

    // AC-010-06: HALF_EVEN (HALF_UP would give 1.55)
    @Test
    void interest_specExampleUsd_halfEvenGives1_54() {
        RateTable.Quote quote = table().quote(Money.of(bd("103.00"), Currency.USD), 365);

        assertThat(quote.interest().amount().toPlainString()).isEqualTo("1.54");
        assertThat(quote.payoutAmount().amount().toPlainString()).isEqualTo("104.54");
    }

    // AC-010-06: every currency x term against an independent computation (exact rational, rounded once)
    @ParameterizedTest
    @CsvSource({"ARS,1000.00", "ARS,123456.78", "ARS,999.99", "USD,100.00", "USD,7777.77", "USD,1234.56"})
    void interest_everyCurrencyAndTerm_matchesTheExactFormulaRoundedOnce(String currency, String amount) {
        Currency c = Currency.valueOf(currency);
        BigDecimal principal = bd(amount);
        if (principal.compareTo(minimums().get(c)) < 0) {
            principal = minimums().get(c);
        }
        for (int term : TERMS) {
            BigDecimal rate = rates().get(c).get(term);
            // exact: principal * rate / 100 * term / 365, no intermediate rounding
            BigDecimal exact = principal.multiply(rate).divide(bd("100"), MathContext.UNLIMITED)
                    .multiply(BigDecimal.valueOf(term)).divide(BigDecimal.valueOf(365), 40, RoundingMode.HALF_EVEN);
            BigDecimal expected = exact.setScale(2, RoundingMode.HALF_EVEN);

            RateTable.Quote quote = table().quote(Money.of(principal, c), term);

            assertThat(quote.interest().amount()).as("%s %s days", c, term).isEqualByComparingTo(expected);
            assertThat(quote.interest().amount().scale()).isEqualTo(2);
            assertThat(quote.payoutAmount().amount()).isEqualByComparingTo(principal.add(expected));
            assertThat(quote.annualRate()).isEqualByComparingTo(rate);
        }
    }

    // AC-010-06: ties that go the wrong way with double or HALF_UP
    @ParameterizedTest
    @CsvSource({
            "1000.50,365,330.16",    // 330.165 -> previous digit even -> down (HALF_UP would give 330.17)
            "1001.50,365,330.50",    // 330.495 -> previous digit odd -> up
            "1002.50,365,330.82",    // 330.825 -> down
            "1003.50,365,331.16"})   // 331.155 -> up to .16
    void interest_exactTies_useHalfEven_neverDoubleArithmetic(String amount, int term, String expected) {
        RateTable.Quote quote = table().quote(ars(amount), term);

        assertThat(quote.interest().amount().toPlainString()).isEqualTo(expected);
    }

    // AC-010-06: rounded once at the end, not per step (30 days of 0.5% on 100.00 is 0.0410... -> 0.04)
    @Test
    void interest_isRoundedOnlyAtTheEnd() {
        // 1000.00 x 29% x 30/365 = 23.8356 -> 23.84. A rate rounded to 2 decimals first, or days/365 rounded, differs.
        assertThat(table().quote(ars("1000.00"), 30).interest().amount().toPlainString()).isEqualTo("23.84");
        // 100.00 USD x 0.5% x 30/365 = 0.0410 -> 0.04
        assertThat(table().quote(Money.of(bd("100.00"), Currency.USD), 30).interest().amount().toPlainString())
                .isEqualTo("0.04");
    }

    // AC-010-06: the interest depends on termDays only, never on the day length
    @Test
    void interest_doesNotChangeWithDayLength_onlyTheMaturityMoves() {
        RateTable.Quote quote = table().quote(ars("100000.00"), 30);
        java.time.Instant start = java.time.Instant.parse("2026-12-13T10:00:00Z");

        DayLength oneDay = new DayLength(java.time.Duration.ofDays(1));
        DayLength oneMinute = new DayLength(java.time.Duration.ofMinutes(1));

        assertThat(oneDay.maturityFrom(start, 30)).isEqualTo(start.plus(java.time.Duration.ofDays(30)));
        assertThat(oneMinute.maturityFrom(start, 30)).isEqualTo(start.plus(java.time.Duration.ofMinutes(30)));
        assertThat(table().quote(ars("100000.00"), 30)).isEqualTo(quote);
    }

    // ------------------------------------------------------------------ AC-010-17 (domain part)

    // AC-010-17
    @Test
    void rateTable_missingRateForAnOfferedTerm_isRejected() {
        var rates = rates();
        rates.put(Currency.USD, Map.of(30, bd("0.50"), 60, bd("0.75"), 90, bd("1.00"), 180, bd("1.25")));

        assertThatThrownBy(() -> new RateTable(TERMS, rates, minimums())).isInstanceOf(IllegalArgumentException.class);
    }

    // AC-010-17
    @Test
    void rateTable_missingCurrencyRates_isRejected() {
        var rates = rates();
        rates.remove(Currency.ARS);

        assertThatThrownBy(() -> new RateTable(TERMS, rates, minimums())).isInstanceOf(IllegalArgumentException.class);
    }

    // AC-010-17
    @Test
    void rateTable_missingMinimum_isRejected() {
        var minimums = minimums();
        minimums.remove(Currency.USD);

        assertThatThrownBy(() -> new RateTable(TERMS, rates(), minimums)).isInstanceOf(IllegalArgumentException.class);
    }

    // AC-010-17
    @ParameterizedTest
    @CsvSource({"-0.01", "100.01", "29.001", "1000.00"})
    void rateTable_invalidRate_isRejected(String rate) {
        var rates = rates();
        rates.put(Currency.ARS, Map.of(30, bd(rate), 60, bd("30.00"), 90, bd("31.00"), 180, bd("32.00"),
                365, bd("33.00")));

        assertThatThrownBy(() -> new RateTable(TERMS, rates, minimums())).isInstanceOf(IllegalArgumentException.class);
    }

    // AC-010-17: the limits of the rate are valid values (0 and 100.00)
    @Test
    void rateTable_rateOfZeroAndOneHundredAreValid() {
        var rates = rates();
        rates.put(Currency.ARS, Map.of(30, bd("0.00"), 60, bd("100.00"), 90, bd("31.00"), 180, bd("32.00"),
                365, bd("33.00")));

        assertThat(new RateTable(TERMS, rates, minimums()).annualRate(Currency.ARS, 60)).isEqualByComparingTo("100");
    }

    // AC-010-17
    @Test
    void dayLength_zeroOrNegative_isRejected() {
        assertThatThrownBy(() -> new DayLength(java.time.Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DayLength(java.time.Duration.ofMinutes(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------------ AC-010-02 (domain rules and limits)

    // AC-010-02: minimum exact, one cent under, payout limit
    @Test
    void quote_minimumAndLimits() {
        assertThat(table().quote(ars("1000.00"), 30)).isNotNull();
        assertThatThrownBy(() -> table().quote(ars("999.99"), 30)).isInstanceOf(AmountBelowMinimumException.class);
        assertThatThrownBy(() -> table().quote(ars("1000000.00"), 30)).isInstanceOf(PayoutAboveMaximumException.class);
        assertThatThrownBy(() -> table().quote(ars("5000.00"), 45)).isInstanceOf(TermNotOfferedException.class);
        assertThat(table().quote(ars("976700.00"), 30).payoutAmount().amount().toPlainString())
                .isEqualTo("999980.25");
    }

    // D-010-02: the table of a deposit is frozen: a new table does not change an already computed quote
    @Test
    void quote_isAValue_changingTheTableLaterDoesNotChangeIt() {
        RateTable.Quote before = table().quote(ars("100000.00"), 30);
        var rates = rates();
        rates.put(Currency.ARS, Map.of(30, bd("50.00"), 60, bd("30.00"), 90, bd("31.00"), 180, bd("32.00"),
                365, bd("33.00")));

        RateTable.Quote after = new RateTable(TERMS, rates, minimums()).quote(ars("100000.00"), 30);

        assertThat(before.interest().amount().toPlainString()).isEqualTo("2383.56");
        assertThat(after.interest().amount().toPlainString()).isNotEqualTo("2383.56");
    }
}
