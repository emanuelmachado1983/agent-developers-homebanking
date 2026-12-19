package com.homebanking.cards.config;

import com.homebanking.cards.application.service.SagaTimeoutSettings;
import com.homebanking.cards.domain.CardPolicy;
import com.homebanking.cards.domain.Merchant;
import com.homebanking.cards.domain.MerchantCatalog;
import com.homebanking.cards.domain.MerchantCategory;
import com.homebanking.cards.domain.TimeoutPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CardsProperties.class)
@EnableScheduling
public class CardsConfig {

    /** UTC clock for the timestamps, the jobs and the saga timeouts (replaceable in tests). */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** Any invalid value of the card product fails the startup. */
    @Bean
    CardPolicy cardPolicy(CardsProperties properties) {
        return new CardPolicy(decimal("credit-limit", properties.creditLimit()), properties.installmentOptions(),
                decimal("financing-rate", properties.financingRate()),
                decimal("minimum-payment-percent", properties.minimumPaymentPercent()),
                decimal("minimum-payment-floor", properties.minimumPaymentFloor()), properties.cycleDays(),
                properties.dueDays(), properties.dayLength());
    }

    /** An empty list, a repeated or malformed id, a bad name or an unknown category fails the startup. */
    @Bean
    MerchantCatalog merchantCatalog(CardsProperties properties) {
        List<Merchant> merchants = new ArrayList<>();
        for (CardsProperties.Merchant configured : properties.merchants()) {
            merchants.add(new Merchant(configured.id(), configured.name(),
                    category(configured.id(), configured.category())));
        }
        return new MerchantCatalog(merchants);
    }

    private static MerchantCategory category(String merchantId, String code) {
        try {
            return MerchantCategory.valueOf(code);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new IllegalArgumentException("cards configuration: merchant " + merchantId + ": unknown category");
        }
    }

    private static BigDecimal decimal(String what, String text) {
        try {
            return new BigDecimal(text.strip());
        } catch (NumberFormatException | NullPointerException e) {
            throw new IllegalArgumentException("cards configuration: " + what + " is missing or not a decimal number");
        }
    }

    /** SPEC-008 timeout policy; same defaults (D-008-03). */
    @Bean
    TimeoutPolicy timeoutPolicy(@Value("${cards.saga.timeout.first:30s}") Duration first,
                                @Value("${cards.saga.timeout.multiplier:2}") double multiplier,
                                @Value("${cards.saga.timeout.max:5m}") Duration max,
                                @Value("${cards.saga.max-attempts:4}") int maxAttempts) {
        return new TimeoutPolicy(first, multiplier, max, maxAttempts);
    }

    @Bean
    SagaTimeoutSettings sagaTimeoutSettings(
            @Value("${cards.saga.timeout.batch-size:100}") int timeoutBatchSize,
            @Value("${cards.closing.batch-size:100}") int closingBatchSize) {
        return new SagaTimeoutSettings(timeoutBatchSize, closingBatchSize);
    }
}
