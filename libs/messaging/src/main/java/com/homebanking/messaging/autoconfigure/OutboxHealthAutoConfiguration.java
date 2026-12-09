package com.homebanking.messaging.autoconfigure;

import com.homebanking.messaging.health.OutboxHealthIndicator;
import com.homebanking.messaging.outbox.OutboxRelay;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.health.autoconfigure.contributor.ConditionalOnEnabledHealthIndicator;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.annotation.Bean;

/**
 * H-12: the {@code outbox} health indicator (bean {@code outboxHealthIndicator}, contributor {@code outbox}): DOWN with
 * details while a row blocks the outbox relay past the H-1 threshold. Only when Actuator is on the classpath; it can be
 * disabled with {@code management.health.outbox.enabled=false}.
 */
@AutoConfiguration(after = MessagingAutoConfiguration.class)
@ConditionalOnClass(HealthIndicator.class)
@ConditionalOnBean(OutboxRelay.class)
@ConditionalOnEnabledHealthIndicator("outbox")
public class OutboxHealthAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(name = "outboxHealthIndicator")
    OutboxHealthIndicator outboxHealthIndicator(OutboxRelay outboxRelay) {
        return new OutboxHealthIndicator(outboxRelay);
    }
}
