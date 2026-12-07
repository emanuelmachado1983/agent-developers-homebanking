package com.homebanking.messaging.autoconfigure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * {@code homebanking.messaging.*} settings.
 *
 * @param outbox outbox relay settings
 */
@ConfigurationProperties("homebanking.messaging")
public record MessagingProperties(@DefaultValue Outbox outbox) {

    /**
     * @param relay relay settings
     */
    public record Outbox(@DefaultValue Relay relay) {
    }

    /**
     * @param enabled     whether the relay starts with the application
     * @param interval    delay between runs
     * @param sendTimeout how long to wait for the broker acknowledgement of one message
     * @param batchSize   rows read per query
     */
    public record Relay(@DefaultValue("true") boolean enabled,
                        @DefaultValue("500ms") Duration interval,
                        @DefaultValue("10s") Duration sendTimeout,
                        @DefaultValue("100") int batchSize) {
    }
}
