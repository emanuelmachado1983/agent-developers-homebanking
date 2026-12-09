package com.homebanking.accounts.config;

import com.homebanking.accounts.adapter.in.messaging.ReplyTopicsProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ReplyTopicsProperties.class)
public class AccountsConfig {

    /** UTC clock for openedAt / recordedAt (replaceable in tests). */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
