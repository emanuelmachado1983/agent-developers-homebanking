package com.homebanking.loans.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** SPEC-014 AC-014-19 / AC-014-02: rate table, limits and day length. */
class LoanOfferTest {

    static final Map<Integer, BigDecimal> RATES = Map.of(6, new BigDecimal("60.00"), 12, new BigDecimal("65.00"));

    private static LoanOffer offer(List<Integer> terms, Map<Integer, BigDecimal> rates, String min, String max) {
        return new LoanOffer(terms, rates, new BigDecimal(min), new BigDecimal(max));
    }

    // AC-014-19
    @Test
    void validOffer_isBuilt() {
        LoanOffer offer = offer(List.of(6, 12), RATES, "10000.00", "1000000.00");

        assertThat(offer.terms()).containsExactly(6, 12);
        assertThat(offer.annualRate(12)).isEqualByComparingTo("65.00");
        assertThat(offer.minimum().amount()).isEqualByComparingTo("10000.00");
        assertThat(offer.maximum().amount()).isEqualByComparingTo("1000000.00");
    }

    // AC-014-19
    @Test
    void termWithoutRate_fails() {
        assertThatThrownBy(() -> offer(List.of(6, 12, 18), RATES, "10000.00", "1000000.00"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // AC-014-19
    @Test
    void rateNotPositiveOverTwoHundredOrMoreThanTwoDecimals_fails() {
        for (String rate : new String[]{"0.00", "-1.00", "200.01", "1000.00", "65.001"}) {
            assertThatThrownBy(() -> offer(List.of(6), Map.of(6, new BigDecimal(rate)), "10000.00", "1000000.00"))
                    .as(rate).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(offer(List.of(6), Map.of(6, new BigDecimal("200.00")), "10000.00", "1000000.00").terms())
                .containsExactly(6);
        assertThat(offer(List.of(6), Map.of(6, new BigDecimal("0.01")), "10000.00", "1000000.00").terms())
                .containsExactly(6);
    }

    // AC-014-19
    @Test
    void invalidLimits_fail() {
        assertThatThrownBy(() -> offer(List.of(6), Map.of(6, new BigDecimal("60.00")), "0.00", "1000000.00"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> offer(List.of(6), Map.of(6, new BigDecimal("60.00")), "-5.00", "1000000.00"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> offer(List.of(6), Map.of(6, new BigDecimal("60.00")), "20000.00", "10000.00"))
                .as("minimum above maximum").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> offer(List.of(6), Map.of(6, new BigDecimal("60.00")), "10000.00", "1000000.01"))
                .as("maximum above the accounts-service command limit").isInstanceOf(IllegalArgumentException.class);
        assertThat(offer(List.of(6), Map.of(6, new BigDecimal("60.00")), "10000.00", "10000.00").terms())
                .as("minimum equal to maximum is allowed").containsExactly(6);
    }

    // AC-014-19
    @Test
    void dayLength_mustBePositive() {
        assertThatThrownBy(() -> new DayLength(Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DayLength(Duration.ofSeconds(-1))).isInstanceOf(IllegalArgumentException.class);
        assertThat(new DayLength(Duration.ofMinutes(1)).value()).isEqualTo(Duration.ofMinutes(1));
    }

    // AC-014-04 / D-014-09: a month is 30 days
    @Test
    void dayLength_aMonthIsThirtyDays() {
        DayLength day = new DayLength(Duration.ofMinutes(1));
        java.time.Instant t = java.time.Instant.parse("2026-12-14T10:00:00Z");

        assertThat(day.afterMonths(t, 2)).isEqualTo(t.plus(Duration.ofMinutes(60)));
        assertThat(day.afterOneDay(t)).isEqualTo(t.plus(Duration.ofMinutes(1)));
    }
}
