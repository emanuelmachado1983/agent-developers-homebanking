package com.homebanking.payments.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * {@code payments.*}: the biller catalog as plain strings (D-012-01). Validated when the domain objects are built,
 * so an invalid catalog stops the service at startup.
 */
@ConfigurationProperties("payments")
public record PaymentsProperties(List<Biller> billers) {

    public PaymentsProperties {
        billers = billers == null ? List.of() : List.copyOf(billers);
    }

    /** One configured biller; {@code referencePattern} binds from {@code reference-pattern}. */
    public record Biller(String id, String name, String category, String currency, String referencePattern) {
    }
}
