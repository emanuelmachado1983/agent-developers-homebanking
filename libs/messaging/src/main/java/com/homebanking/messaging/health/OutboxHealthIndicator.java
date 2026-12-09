package com.homebanking.messaging.health;

import com.homebanking.messaging.outbox.OutboxRelay;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;

/**
 * H-12: the {@code outbox} health indicator. DOWN while a row keeps failing past the H-1 threshold (it blocks every
 * later row, strict order), with the blocked row's {@code messageId}, {@code messageType}, {@code topic}, failure
 * count and {@code since} (first failure of the streak) as details. UP otherwise. Never the payload nor the DB id.
 */
public class OutboxHealthIndicator implements HealthIndicator {

    private final OutboxRelay relay;

    public OutboxHealthIndicator(OutboxRelay relay) {
        this.relay = relay;
    }

    @Override
    public Health health() {
        return relay.blockedRow()
                .map(blocked -> Health.down()
                        .withDetail("blockedMessageId", blocked.messageId())
                        .withDetail("messageType", blocked.messageType())
                        .withDetail("topic", blocked.topic())
                        .withDetail("failureCount", blocked.failureCount())
                        .withDetail("since", blocked.since().toString())
                        .build())
                .orElseGet(() -> Health.up().build());
    }
}
