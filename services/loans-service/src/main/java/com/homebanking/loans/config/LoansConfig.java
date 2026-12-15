package com.homebanking.loans.config;

import com.homebanking.loans.application.service.SagaTimeoutSettings;
import com.homebanking.loans.domain.DayLength;
import com.homebanking.loans.domain.LoanOffer;
import com.homebanking.loans.domain.TimeoutPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LoansProperties.class)
@EnableScheduling
public class LoansConfig {

    /** UTC clock for the timestamps, the jobs and the saga timeouts (replaceable in tests). */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** D-014-09. A non-positive value fails the startup. */
    @Bean
    DayLength dayLength(LoansProperties properties) {
        return new DayLength(properties.dayLength());
    }

    /** D-014-01. An incomplete or invalid table or limits fail the startup. */
    @Bean
    LoanOffer loanOffer(LoansProperties properties) {
        Map<Integer, BigDecimal> rates = new HashMap<>();
        properties.rates().forEach((term, rate) -> rates.put(term, decimal("rate for term " + term, rate)));
        return new LoanOffer(properties.terms(), rates, decimal("minimum-amount", properties.minimumAmount()),
                decimal("maximum-amount", properties.maximumAmount()));
    }

    private static BigDecimal decimal(String what, String text) {
        try {
            return new BigDecimal(text.strip());
        } catch (NumberFormatException | NullPointerException e) {
            throw new IllegalArgumentException("loans configuration: " + what + " is missing or not a decimal number");
        }
    }

    /** SPEC-008 timeout policy; same defaults (D-008-03). */
    @Bean
    TimeoutPolicy timeoutPolicy(@Value("${loans.saga.timeout.first:30s}") Duration first,
                                @Value("${loans.saga.timeout.multiplier:2}") double multiplier,
                                @Value("${loans.saga.timeout.max:5m}") Duration max,
                                @Value("${loans.saga.max-attempts:4}") int maxAttempts) {
        return new TimeoutPolicy(first, multiplier, max, maxAttempts);
    }

    @Bean
    SagaTimeoutSettings sagaTimeoutSettings(
            @Value("${loans.saga.timeout.batch-size:100}") int timeoutBatchSize,
            @Value("${loans.collection.batch-size:100}") int collectionBatchSize) {
        return new SagaTimeoutSettings(timeoutBatchSize, collectionBatchSize);
    }
}
