package com.homebanking.transfers.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
public class TransfersConfig {

    /** UTC clock for createdAt / updatedAt (replaceable in tests). */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
