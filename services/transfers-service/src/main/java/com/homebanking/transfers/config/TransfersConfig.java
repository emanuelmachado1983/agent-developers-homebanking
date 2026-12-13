package com.homebanking.transfers.config;

import com.homebanking.transfers.application.service.SagaTimeoutSettings;
import com.homebanking.transfers.domain.TimeoutPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
public class TransfersConfig {

    /** UTC clock for createdAt / updatedAt and the saga timeouts (replaceable in tests). */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** SPEC-008 timeout policy; defaults of D-008-03. */
    @Bean
    TimeoutPolicy timeoutPolicy(@Value("${transfers.saga.timeout.first:30s}") Duration first,
                                @Value("${transfers.saga.timeout.multiplier:2}") double multiplier,
                                @Value("${transfers.saga.timeout.max:5m}") Duration max,
                                @Value("${transfers.saga.max-attempts:4}") int maxAttempts) {
        return new TimeoutPolicy(first, multiplier, max, maxAttempts);
    }

    @Bean
    SagaTimeoutSettings sagaTimeoutSettings(@Value("${transfers.saga.timeout.batch-size:100}") int batchSize) {
        return new SagaTimeoutSettings(batchSize);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnProperty(name = "transfers.saga.timeout.scheduling-enabled", havingValue = "true",
            matchIfMissing = true)
    static class SchedulingConfig {
    }
}
