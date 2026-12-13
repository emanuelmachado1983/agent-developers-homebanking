package com.homebanking.fixeddeposits.config;

import com.homebanking.fixeddeposits.application.service.SagaTimeoutSettings;
import com.homebanking.fixeddeposits.domain.Currency;
import com.homebanking.fixeddeposits.domain.DayLength;
import com.homebanking.fixeddeposits.domain.RateTable;
import com.homebanking.fixeddeposits.domain.TimeoutPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(FixedDepositsProperties.class)
@EnableScheduling
public class FixedDepositsConfig {

    /** UTC clock for the timestamps, the jobs and the saga timeouts (replaceable in tests). */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** D-010-04. A non-positive value fails the startup. */
    @Bean
    DayLength dayLength(FixedDepositsProperties properties) {
        return new DayLength(properties.dayLength());
    }

    /** D-010-02. An incomplete or invalid table (missing rate or minimum, bad rate, unknown currency) fails the startup. */
    @Bean
    RateTable rateTable(FixedDepositsProperties properties) {
        Map<Currency, Map<Integer, BigDecimal>> rates = new EnumMap<>(Currency.class);
        properties.rates().forEach((code, byTerm) -> {
            Map<Integer, BigDecimal> parsed = new HashMap<>();
            byTerm.forEach((term, rate) -> parsed.put(term, decimal("rate " + code + "/" + term, rate)));
            rates.put(currency(code), parsed);
        });
        Map<Currency, BigDecimal> minimums = new EnumMap<>(Currency.class);
        properties.minimumAmount().forEach((code, minimum) ->
                minimums.put(currency(code), decimal("minimum-amount " + code, minimum)));
        return new RateTable(properties.terms(), rates, minimums);
    }

    private static Currency currency(String code) {
        return Currency.fromCode(code).orElseThrow(
                () -> new IllegalArgumentException("fixed-deposits configuration: unknown currency " + code));
    }

    private static BigDecimal decimal(String what, String text) {
        try {
            return new BigDecimal(text.strip());
        } catch (NumberFormatException | NullPointerException e) {
            throw new IllegalArgumentException("fixed-deposits configuration: " + what + " is not a decimal number");
        }
    }

    /** SPEC-008 timeout policy; same defaults (D-008-03). */
    @Bean
    TimeoutPolicy timeoutPolicy(@Value("${fixed-deposits.saga.timeout.first:30s}") Duration first,
                                @Value("${fixed-deposits.saga.timeout.multiplier:2}") double multiplier,
                                @Value("${fixed-deposits.saga.timeout.max:5m}") Duration max,
                                @Value("${fixed-deposits.saga.max-attempts:4}") int maxAttempts) {
        return new TimeoutPolicy(first, multiplier, max, maxAttempts);
    }

    @Bean
    SagaTimeoutSettings sagaTimeoutSettings(
            @Value("${fixed-deposits.saga.timeout.batch-size:100}") int timeoutBatchSize,
            @Value("${fixed-deposits.maturity.batch-size:100}") int maturityBatchSize) {
        return new SagaTimeoutSettings(timeoutBatchSize, maturityBatchSize);
    }
}
