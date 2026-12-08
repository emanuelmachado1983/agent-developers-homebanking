package com.homebanking.messaging.kafka;

import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.annotation.RetryableTopic;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * H-5: partition/replication constants are defined once ({@link TopicDefaults}); the retry annotation and the
 * retry/DLT defaults use the same values. EVENTS.md: all topics 3 partitions, replication factor 1.
 */
class TopicConstantsTest {

    // H-5 (EVENTS.md values)
    @Test
    void topicDefaults_areThreePartitionsAndReplicationFactorOne() {
        assertThat(TopicDefaults.PARTITIONS).isEqualTo(3);
        assertThat(TopicDefaults.REPLICAS).isEqualTo(1);
        NewTopic topic = TopicDefaults.producedTopic("any.topic");
        assertThat(topic.numPartitions()).isEqualTo(TopicDefaults.PARTITIONS);
        assertThat(topic.replicationFactor()).isEqualTo((short) TopicDefaults.REPLICAS);
    }

    // H-5: the annotation-friendly String constants equal TopicDefaults
    @Test
    void retryDefaults_partitionAndReplicationEqualTopicDefaults() {
        assertThat(RetryDefaults.PARTITIONS).isEqualTo(String.valueOf(TopicDefaults.PARTITIONS));
        assertThat(RetryDefaults.REPLICATION_FACTOR).isEqualTo(String.valueOf(TopicDefaults.REPLICAS));
    }

    // H-5: @HomebankingRetryableTopic creates retry/DLT topics with the TopicDefaults values
    @Test
    void homebankingRetryableTopic_usesTopicDefaults() {
        RetryableTopic retryable = HomebankingRetryableTopic.class.getAnnotation(RetryableTopic.class);
        assertThat(retryable).isNotNull();
        assertThat(Integer.parseInt(retryable.numPartitions())).isEqualTo(TopicDefaults.PARTITIONS);
        assertThat(Integer.parseInt(retryable.replicationFactor())).isEqualTo(TopicDefaults.REPLICAS);
    }
}
