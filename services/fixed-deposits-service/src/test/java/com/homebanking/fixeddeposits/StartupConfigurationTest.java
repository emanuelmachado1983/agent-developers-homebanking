package com.homebanking.fixeddeposits;

import com.homebanking.fixeddeposits.config.FixedDepositsConfig;
import com.homebanking.fixeddeposits.domain.Currency;
import com.homebanking.fixeddeposits.domain.DayLength;
import com.homebanking.fixeddeposits.domain.RateTable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AC-010-17: the configuration beans of the service are built from the properties; an incomplete or invalid rate
 * table, a missing minimum or a non-positive day length stop the application context (so the service startup).
 */
class StartupConfigurationTest {

    private static final List<String> VALID = List.of(
            "fixed-deposits.day-length=1d",
            "fixed-deposits.terms=30,60,90,180,365",
            "fixed-deposits.rates.ARS.30=29.00", "fixed-deposits.rates.ARS.60=30.00",
            "fixed-deposits.rates.ARS.90=31.00", "fixed-deposits.rates.ARS.180=32.00",
            "fixed-deposits.rates.ARS.365=33.00",
            "fixed-deposits.rates.USD.30=0.50", "fixed-deposits.rates.USD.60=0.75",
            "fixed-deposits.rates.USD.90=1.00", "fixed-deposits.rates.USD.180=1.25",
            "fixed-deposits.rates.USD.365=1.50",
            "fixed-deposits.minimum-amount.ARS=1000.00", "fixed-deposits.minimum-amount.USD=100.00");

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(ctx -> ctx.getBeanFactory().setConversionService(
                    org.springframework.boot.convert.ApplicationConversionService.getSharedInstance()))
            .withUserConfiguration(FixedDepositsConfig.class);

    private static String[] without(String prefix, String... extra) {
        List<String> values = new ArrayList<>(VALID.stream().filter(v -> !v.startsWith(prefix)).toList());
        values.addAll(List.of(extra));
        return values.toArray(String[]::new);
    }

    // AC-010-17: the spec table starts
    @Test
    void validTable_startsAndTheBeansHaveTheConfiguredValues() {
        runner.withPropertyValues(VALID.toArray(String[]::new)).run(context -> {
            assertThat(context).hasNotFailed();
            RateTable table = context.getBean(RateTable.class);
            assertThat(table.terms()).containsExactly(30, 60, 90, 180, 365);
            assertThat(table.annualRate(Currency.USD, 365)).isEqualByComparingTo("1.50");
            assertThat(table.minimum(Currency.ARS).amount()).isEqualByComparingTo("1000.00");
            assertThat(context.getBean(DayLength.class).value()).isEqualTo(java.time.Duration.ofDays(1));
        });
    }

    // AC-010-17
    @Test
    void missingRateForAnOfferedTerm_failsTheStartup() {
        runner.withPropertyValues(without("fixed-deposits.rates.USD.180")).run(c -> assertThat(c).hasFailed());
    }

    // AC-010-17
    @Test
    void aCurrencyWithoutAnyRate_failsTheStartup() {
        runner.withPropertyValues(without("fixed-deposits.rates.USD")).run(c -> assertThat(c).hasFailed());
    }

    // AC-010-17
    @Test
    void missingMinimum_failsTheStartup() {
        runner.withPropertyValues(without("fixed-deposits.minimum-amount.USD")).run(c -> assertThat(c).hasFailed());
    }

    // AC-010-17
    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "100.01", "29.001", "abc", ""})
    void invalidRate_failsTheStartup(String rate) {
        runner.withPropertyValues(without("fixed-deposits.rates.ARS.30", "fixed-deposits.rates.ARS.30=" + rate))
                .run(c -> assertThat(c).hasFailed());
    }

    // AC-010-17
    @ParameterizedTest
    @ValueSource(strings = {"0s", "-1m", "0d"})
    void nonPositiveDayLength_failsTheStartup(String dayLength) {
        runner.withPropertyValues(without("fixed-deposits.day-length", "fixed-deposits.day-length=" + dayLength))
                .run(c -> assertThat(c).hasFailed());
    }

    // AC-010-17 / D-010-04: 1m is a valid day length (dev profile)
    @Test
    void dayLengthOfOneMinute_isValid() {
        runner.withPropertyValues(without("fixed-deposits.day-length", "fixed-deposits.day-length=1m"))
                .run(c -> assertThat(c).hasNotFailed());
    }
}
