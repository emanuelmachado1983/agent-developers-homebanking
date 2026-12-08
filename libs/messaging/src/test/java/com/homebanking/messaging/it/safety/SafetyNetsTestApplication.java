package com.homebanking.messaging.it.safety;

import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;

/**
 * H-7: a non-web service with only the messaging library and no component scanning. Each test adds the
 * configuration classes of this package it needs (a listener, its own record interceptor, a retry-topic
 * configuration, ...) to check whether the application starts.
 */
@SpringBootConfiguration
@EnableAutoConfiguration
public class SafetyNetsTestApplication {

    public static final String TOPIC = "test.safety-in";
}
