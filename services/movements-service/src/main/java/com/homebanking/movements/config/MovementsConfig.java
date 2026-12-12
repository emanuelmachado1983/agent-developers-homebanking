package com.homebanking.movements.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
public class MovementsConfig {

    /** UTC clock (replaceable in tests); used by the idempotency guard of libs/messaging. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
