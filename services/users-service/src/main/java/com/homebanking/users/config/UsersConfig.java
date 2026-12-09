package com.homebanking.users.config;

import com.homebanking.users.adapter.out.security.JwtProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** Bean wiring that is not a component: the clock (UTC) and the JWT properties. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(JwtProperties.class)
public class UsersConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
