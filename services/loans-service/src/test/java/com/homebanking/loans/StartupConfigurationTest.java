package com.homebanking.loans;

import com.homebanking.loans.config.LoansConfig;
import com.homebanking.loans.domain.DayLength;
import com.homebanking.loans.domain.LoanOffer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** AC-014-19: the rate table, the limits and the day length are validated when the context starts. */
class StartupConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(ctx -> ctx.getBeanFactory().setConversionService(
                    org.springframework.boot.convert.ApplicationConversionService.getSharedInstance()))
            .withUserConfiguration(LoansConfig.class);

    private static String[] valid(String... overrides) {
        List<String> values = new ArrayList<>(List.of(
                "loans.day-length=1d",
                "loans.terms[0]=6", "loans.terms[1]=12",
                "loans.rates.6=60.00", "loans.rates.12=65.00",
                "loans.minimum-amount=10000.00", "loans.maximum-amount=1000000.00"));
        for (String override : overrides) {
            String key = override.substring(0, override.indexOf('='));
            values.removeIf(v -> v.startsWith(key + "=") || key.equals("-" + v.substring(0, v.indexOf('='))));
            if (!key.startsWith("-")) {
                values.add(override);
            }
        }
        return values.toArray(String[]::new);
    }

    private void assertFails(String... overrides) {
        runner.withPropertyValues(valid(overrides)).run(c -> assertThat(c).hasFailed());
    }

    // AC-014-19
    @Test
    void validConfiguration_starts() {
        runner.withPropertyValues(valid()).run(c -> {
            assertThat(c).hasNotFailed();
            assertThat(c.getBean(LoanOffer.class).terms()).containsExactly(6, 12);
            assertThat(c.getBean(DayLength.class).value()).hasMinutes(24 * 60);
        });
    }

    // AC-014-19
    @Test
    void termWithoutRate_failsTheStartup() {
        assertFails("loans.terms[2]=18");
        assertFails("-loans.rates.12=65.00");
    }

    // AC-014-19
    @Test
    void invalidRates_failTheStartup() {
        assertFails("loans.rates.6=0.00");
        assertFails("loans.rates.6=-5.00");
        assertFails("loans.rates.6=200.01");
        assertFails("loans.rates.6=60.001");
        assertFails("loans.rates.6=abc");
    }

    // AC-014-19
    @Test
    void invalidLimits_failTheStartup() {
        assertFails("loans.minimum-amount=0.00");
        assertFails("loans.minimum-amount=-1.00");
        assertFails("loans.minimum-amount=2000000.00");
        assertFails("loans.maximum-amount=1000000.01");
        assertFails("loans.maximum-amount=5000000.00");
        assertFails("loans.minimum-amount=20000.00", "loans.maximum-amount=10000.00");
        assertFails("loans.maximum-amount=abc");
        assertFails("-loans.minimum-amount=10000.00");
        assertFails("-loans.maximum-amount=1000000.00");
    }

    // AC-014-19
    @Test
    void nonPositiveDayLength_failsTheStartup() {
        assertFails("loans.day-length=0s");
        assertFails("loans.day-length=-1m");
    }

    // AC-014-19
    @Test
    void positiveDayLength_isAccepted() {
        runner.withPropertyValues(valid("loans.day-length=1m")).run(c -> {
            assertThat(c).hasNotFailed();
            assertThat(c.getBean(DayLength.class).value()).hasMinutes(1);
        });
    }

    // AC-014-19
    @Test
    void emptyTerms_failTheStartup() {
        assertFails("-loans.terms[0]=6", "-loans.terms[1]=12", "-loans.rates.6=60.00", "-loans.rates.12=65.00");
    }
}
