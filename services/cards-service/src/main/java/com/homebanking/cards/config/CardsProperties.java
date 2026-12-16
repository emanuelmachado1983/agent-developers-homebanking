package com.homebanking.cards.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * {@code cards.*}: the card product, the cycle and the merchant catalog, as plain values (SPEC-016). Rates, limits and
 * percentages are strings, never floating point. Validated when the domain objects are built, so an invalid
 * configuration stops the service at startup.
 */
@ConfigurationProperties("cards")
public record CardsProperties(String creditLimit, List<Integer> installmentOptions, String financingRate,
                              String minimumPaymentPercent, String minimumPaymentFloor, int cycleDays, int dueDays,
                              Duration dayLength, List<Merchant> merchants) {

    public CardsProperties {
        dayLength = dayLength == null ? Duration.ofDays(1) : dayLength;
        installmentOptions = installmentOptions == null ? List.of() : List.copyOf(installmentOptions);
        merchants = merchants == null ? List.of() : List.copyOf(merchants);
    }

    /** One configured merchant. */
    public record Merchant(String id, String name, String category) {
    }
}
