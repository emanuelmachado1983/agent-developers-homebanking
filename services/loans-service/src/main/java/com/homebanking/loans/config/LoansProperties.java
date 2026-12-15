package com.homebanking.loans.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * {@code loans.*}: the offer and the day length, as plain values (D-014-01, D-014-09). Rates and limits are strings,
 * never floating point. Validated when the domain objects are built, so an invalid configuration stops the service at
 * startup.
 *
 * @param dayLength     how long one day lasts (default {@code 1d})
 * @param terms         offered terms in months
 * @param rates         TNA in percent per term
 * @param minimumAmount minimum amount (ARS)
 * @param maximumAmount maximum amount (ARS), at most {@code 1000000.00}
 */
@ConfigurationProperties("loans")
public record LoansProperties(Duration dayLength, List<Integer> terms, Map<Integer, String> rates,
                              String minimumAmount, String maximumAmount) {

    public LoansProperties {
        dayLength = dayLength == null ? Duration.ofDays(1) : dayLength;
        terms = terms == null ? List.of() : List.copyOf(terms);
        rates = rates == null ? Map.of() : Map.copyOf(rates);
    }
}
