package com.homebanking.cards.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Pure domain: installment split, interest, minimum payment, dates (SPEC-016, no Spring). */
class CardPolicyTest {

    static CardPolicy policy() {
        return new CardPolicy(new BigDecimal("500000.00"), List.of(1, 3, 6, 12), new BigDecimal("80.00"),
                new BigDecimal("10.00"), new BigDecimal("1000.00"), 30, 10, Duration.ofDays(1));
    }

    static Money ars(String amount) {
        return Money.ars(new BigDecimal(amount));
    }

    private static List<String> split(String amount, int n) {
        return policy().split(ars(amount), n).stream().map(m -> m.amount().toPlainString()).toList();
    }

    // AC-016-04
    @Test
    void split_1000In3_is333_33_333_33_333_34() {
        assertThat(split("1000.00", 3)).containsExactly("333.33", "333.33", "333.34");
    }

    // AC-016-04
    @Test
    void split_100In6_isFiveTimes16_67_andLast16_65() {
        assertThat(split("100.00", 6)).containsExactly("16.67", "16.67", "16.67", "16.67", "16.67", "16.65");
    }

    // AC-016-04
    @Test
    void split_500In12_is11Times41_67_andLast41_63() {
        List<String> parts = split("500.00", 12);
        assertThat(parts).hasSize(12);
        assertThat(parts.subList(0, 11)).containsOnly("41.67");
        assertThat(parts.get(11)).isEqualTo("41.63");
    }

    // AC-016-04
    @Test
    void split_250In1_isTheWholeAmount() {
        assertThat(split("250.00", 1)).containsExactly("250.00");
    }

    // AC-016-04: the sum of the installments is the amount for every option and many amounts
    @ParameterizedTest
    @ValueSource(ints = {1, 3, 6, 12})
    void split_sumIsAlwaysTheAmount_forEveryOffered(int n) {
        for (String amount : List.of("1.00", "10.00", "99.99", "100.00", "333.33", "1000.00", "1234.57", "50000.01",
                "999999.99", "1000000.00", "7.77", "0.99", "12345.65")) {
            List<Money> parts = policy().split(ars(amount), n);
            BigDecimal sum = parts.stream().map(Money::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(parts).as(amount + " in " + n).hasSize(n);
            assertThat(sum).as(amount + " in " + n).isEqualByComparingTo(amount);
            BigDecimal share = new BigDecimal(amount).divide(BigDecimal.valueOf(n), 2,
                    java.math.RoundingMode.HALF_EVEN);
            for (int i = 0; i < n - 1; i++) {
                assertThat(parts.get(i).amount()).as(amount + " in " + n + " #" + (i + 1)).isEqualByComparingTo(share);
            }
        }
    }

    // AC-016-06: minimum examples, exact
    @ParameterizedTest
    @CsvSource({"50000.00,5000.00", "8000.00,1000.00", "600.00,600.00", "12345.65,1234.56", "0.00,0.00",
            "10000.00,1000.00", "1000.00,1000.00", "1000.01,1000.00", "10000.01,1000.00", "10005.00,1000.50",
            "0.01,0.01", "999.99,999.99", "11500.00,1150.00", "16933.33,1693.33"})
    void minimumPayment_examples(String total, String expected) {
        assertThat(policy().minimumPayment(ars(total)).amount()).isEqualByComparingTo(expected);
    }

    // AC-016-06: HALF_EVEN on the exact tie 1234.565 -> 1234.56 and 1234.575 -> 1234.58
    @ParameterizedTest
    @CsvSource({"12345.65,1234.56", "12345.75,1234.58", "12346.35,1234.64", "12346.25,1234.62"})
    void minimumPayment_roundsHalfEven(String total, String expected) {
        assertThat(policy().minimumPayment(ars(total)).amount()).isEqualByComparingTo(expected);
    }

    // AC-016-06: never above the balance, never negative
    @Test
    void minimumPayment_neverExceedsTheBalance() {
        CardPolicy highFloor = new CardPolicy(new BigDecimal("500000.00"), List.of(1), new BigDecimal("80.00"),
                new BigDecimal("10.00"), new BigDecimal("5000.00"), 30, 10, Duration.ofDays(1));
        assertThat(highFloor.minimumPayment(ars("300.00")).amount()).isEqualByComparingTo("300.00");
        assertThat(highFloor.minimumPayment(ars("0.00")).amount()).isEqualByComparingTo("0.00");
    }

    // AC-016-06: interest example and rounding
    @ParameterizedTest
    @CsvSource({"10000.00,666.67", "6500.00,433.33", "0.00,0.00", "100.00,6.67", "1.00,0.07", "0.01,0.00",
            "15.00,1.00", "600000.00,40000.00"})
    void interest_oneMonthOfTna(String unpaid, String expected) {
        assertThat(policy().interest(ars(unpaid)).amount()).isEqualByComparingTo(expected);
    }

    // AC-016-05: closing and due dates
    @Test
    void closingAndDueDates_followCycleAndDayLength() {
        CardPolicy hourly = new CardPolicy(new BigDecimal("500000.00"), List.of(1), new BigDecimal("80.00"),
                new BigDecimal("10.00"), new BigDecimal("1000.00"), 30, 10, Duration.ofHours(1));
        Instant issued = Instant.parse("2026-12-01T00:00:00Z");

        assertThat(hourly.closingAt(issued, 1)).isEqualTo(issued.plus(Duration.ofHours(30)));
        assertThat(hourly.closingAt(issued, 3)).isEqualTo(issued.plus(Duration.ofHours(90)));
        assertThat(hourly.dueAt(hourly.closingAt(issued, 1))).isEqualTo(issued.plus(Duration.ofHours(40)));
        assertThat(policy().closingAt(issued, 2)).isEqualTo(issued.plus(Duration.ofDays(60)));
    }

    // AC-016-02: the domain rejects invalid configuration (each rule)
    @Test
    void invalidPolicies_areRejected() {
        BigDecimal limit = new BigDecimal("500000.00");
        BigDecimal rate = new BigDecimal("80.00");
        BigDecimal pct = new BigDecimal("10.00");
        BigDecimal floor = new BigDecimal("1000.00");
        Duration day = Duration.ofDays(1);
        List<Integer> opts = List.of(1, 3);
        for (BigDecimal bad : new BigDecimal[]{BigDecimal.ZERO, new BigDecimal("-1"), new BigDecimal("1000000.01"),
                new BigDecimal("1.001")}) {
            assertThatThrownBy(() -> new CardPolicy(bad, opts, rate, pct, floor, 30, 10, day))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> new CardPolicy(limit, List.of(3, 6), rate, pct, floor, 30, 10, day))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CardPolicy(limit, List.of(1, 25), rate, pct, floor, 30, 10, day))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CardPolicy(limit, List.of(1, 3, 3), rate, pct, floor, 30, 10, day))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CardPolicy(limit, opts, new BigDecimal("200.01"), pct, floor, 30, 10, day))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CardPolicy(limit, opts, rate, new BigDecimal("100.01"), floor, 30, 10, day))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CardPolicy(limit, opts, rate, pct, new BigDecimal("-1"), 30, 10, day))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CardPolicy(limit, opts, rate, pct, floor, 30, 30, day))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CardPolicy(limit, opts, rate, pct, floor, 0, 0, day))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CardPolicy(limit, opts, rate, pct, floor, 30, 10, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
