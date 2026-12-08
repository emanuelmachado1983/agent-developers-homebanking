package com.homebanking.messaging.it.safety;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * The {@link TaskScheduler} a service needs when it brings its own retry-topic configuration (Spring Kafka requires
 * one). Without it the application would fail for that reason instead of the H-7 check under test.
 */
@Configuration(proxyBeanMethods = false)
public class RetrySchedulerConfig {

    @Bean
    TaskScheduler taskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setThreadNamePrefix("service-retry-");
        return scheduler;
    }
}
