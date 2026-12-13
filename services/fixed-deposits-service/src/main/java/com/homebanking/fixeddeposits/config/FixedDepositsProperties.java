package com.homebanking.fixeddeposits.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * {@code fixed-deposits.*}: the rate table and the day length, as plain values (D-010-02, D-010-04). Rates and
 * minimums are strings, never floating point. Validated when the domain objects are built, so an invalid
 * configuration stops the service at startup.
 *
 * @param dayLength     how long one day of a deposit lasts (default {@code 1d})
 * @param terms         offered terms in days
 * @param rates         TNA in percent: currency → term → rate
 * @param minimumAmount minimum amount per currency
 */
@ConfigurationProperties("fixed-deposits")
public record FixedDepositsProperties(Duration dayLength, List<Integer> terms, Map<String, Map<Integer, String>> rates,
                                      Map<String, String> minimumAmount) {

    public FixedDepositsProperties {
        dayLength = dayLength == null ? Duration.ofDays(1) : dayLength;
        terms = terms == null ? List.of() : List.copyOf(terms);
        rates = rates == null ? Map.of() : Map.copyOf(rates);
        minimumAmount = minimumAmount == null ? Map.of() : Map.copyOf(minimumAmount);
    }
}
