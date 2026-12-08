package com.homebanking.messaging.kafka;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Helper for the {@code NewTopic} beans each service declares for the topics it produces
 * (3 partitions, replication factor 1). {@link #PARTITIONS} and {@link #REPLICAS} are the single definition of these
 * values (H-5): retry/DLT topics ({@link RetryDefaults}) use them too.
 */
public final class TopicDefaults {

    public static final int PARTITIONS = 3;
    public static final int REPLICAS = 1;

    private TopicDefaults() {
    }

    public static NewTopic producedTopic(String name) {
        return TopicBuilder.name(name).partitions(PARTITIONS).replicas(REPLICAS).build();
    }
}
