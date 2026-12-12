package com.homebanking.movements.adapter.in.messaging;

import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.listener.ConsumerSeekAware;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * D-006-04: the read model is rebuilt from the log on every startup. The first time this listener gets a partition of
 * its <b>main</b> topic it seeks to the beginning. Retry topics and DLTs (served by the same bean) are not replayed.
 * Each partition is replayed once per application instance, so a later rebalance does not replay again. The replay
 * is safe because every projection is idempotent (messageId and natural key).
 */
abstract class ReplayFromBeginningListener implements ConsumerSeekAware {

    private final String mainTopic;
    private final Set<TopicPartition> replayed = ConcurrentHashMap.newKeySet();

    ReplayFromBeginningListener(String mainTopic) {
        this.mainTopic = mainTopic;
    }

    @Override
    public void onPartitionsAssigned(Map<TopicPartition, Long> assignments, ConsumerSeekCallback callback) {
        for (TopicPartition partition : assignments.keySet()) {
            if (mainTopic.equals(partition.topic()) && replayed.add(partition)) {
                callback.seekToBeginning(partition.topic(), partition.partition());
            }
        }
    }
}
