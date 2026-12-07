package com.homebanking.messaging.kafka;

import com.homebanking.messaging.InvalidMessageException;
import org.springframework.kafka.annotation.BackOff;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.retrytopic.TopicSuffixingStrategy;
import org.springframework.kafka.support.serializer.DeserializationException;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * {@link RetryableTopic} with the project defaults ({@link RetryDefaults}). Optional (D-13): every {@code @KafkaListener}
 * already gets the same settings from the global {@code RetryTopicConfiguration} of the messaging auto-configuration;
 * a listener annotated with any {@code @RetryableTopic} (this one included) uses the annotation instead.
 * <ul>
 *     <li>3 attempts in total, backoff 1 s → 2 s, topics {@code <topic>-retry-0}, {@code <topic>-retry-1}, {@code <topic>-dlt}</li>
 *     <li>{@link InvalidMessageException} and deserialization errors are not retried: straight to the DLT</li>
 *     <li>retry and DLT topics are created with 3 partitions, replication factor 1</li>
 * </ul>
 * Business rejections must be replies, never exceptions.
 */
@Target({ElementType.METHOD, ElementType.TYPE, ElementType.ANNOTATION_TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@RetryableTopic(
        attempts = RetryDefaults.ATTEMPTS,
        backOff = @BackOff(delay = RetryDefaults.INITIAL_DELAY_MS, multiplier = RetryDefaults.MULTIPLIER),
        topicSuffixingStrategy = TopicSuffixingStrategy.SUFFIX_WITH_INDEX_VALUE,
        retryTopicSuffix = RetryDefaults.RETRY_TOPIC_SUFFIX,
        dltTopicSuffix = RetryDefaults.DLT_TOPIC_SUFFIX,
        numPartitions = RetryDefaults.PARTITIONS,
        replicationFactor = RetryDefaults.REPLICATION_FACTOR,
        exclude = {InvalidMessageException.class, DeserializationException.class},
        traversingCauses = "true")
public @interface HomebankingRetryableTopic {
}
