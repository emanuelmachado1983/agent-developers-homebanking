package com.homebanking.accounts.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
public class AccountsConfig {

    /** UTC clock for openedAt / recordedAt (replaceable in tests). */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
