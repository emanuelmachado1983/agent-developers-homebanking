package com.homebanking.fixeddeposits.it;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.Instant;

/** Replaces the service's Clock with a {@link MutableClock} (starts at the real "now", then only moves on demand). */
@TestConfiguration(proxyBeanMethods = false)
class TestClockConfig {

    @Bean
    @Primary
    MutableClock testClock() {
        // whole milliseconds: the database keeps microseconds, so a deadline "exactly now" must survive the round trip
        return new MutableClock(Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
    }
}
