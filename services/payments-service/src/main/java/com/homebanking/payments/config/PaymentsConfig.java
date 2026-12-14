package com.homebanking.payments.config;

import com.homebanking.payments.application.service.SagaTimeoutSettings;
import com.homebanking.payments.domain.Biller;
import com.homebanking.payments.domain.BillerCatalog;
import com.homebanking.payments.domain.BillerCategory;
import com.homebanking.payments.domain.Currency;
import com.homebanking.payments.domain.TimeoutPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PaymentsProperties.class)
@EnableScheduling
public class PaymentsConfig {

    /** UTC clock for the timestamps and the saga timeouts (replaceable in tests). */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * D-012-01. An empty list, a repeated or malformed id, a blank or too long name, an unknown category or currency
     * or a pattern that does not compile fails the startup.
     */
    @Bean
    BillerCatalog billerCatalog(PaymentsProperties properties) {
        List<Biller> billers = new ArrayList<>();
        for (PaymentsProperties.Biller configured : properties.billers()) {
            String id = configured.id();
            billers.add(new Biller(id, configured.name(), category(id, configured.category()),
                    currency(id, configured.currency()), configured.referencePattern()));
        }
        return new BillerCatalog(billers);
    }

    private static BillerCategory category(String billerId, String code) {
        try {
            return BillerCategory.valueOf(code);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new IllegalArgumentException("payments configuration: biller " + billerId + ": unknown category");
        }
    }

    private static Currency currency(String billerId, String code) {
        return Currency.fromCode(code).orElseThrow(() ->
                new IllegalArgumentException("payments configuration: biller " + billerId + ": unknown currency"));
    }

    /** SPEC-008 timeout policy; same defaults (D-008-03). */
    @Bean
    TimeoutPolicy timeoutPolicy(@Value("${payments.saga.timeout.first:30s}") Duration first,
                                @Value("${payments.saga.timeout.multiplier:2}") double multiplier,
                                @Value("${payments.saga.timeout.max:5m}") Duration max,
                                @Value("${payments.saga.max-attempts:4}") int maxAttempts) {
        return new TimeoutPolicy(first, multiplier, max, maxAttempts);
    }

    @Bean
    SagaTimeoutSettings sagaTimeoutSettings(@Value("${payments.saga.timeout.batch-size:100}") int timeoutBatchSize) {
        return new SagaTimeoutSettings(timeoutBatchSize);
    }
}
