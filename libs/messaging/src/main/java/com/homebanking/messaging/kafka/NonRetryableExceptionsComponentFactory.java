package com.homebanking.messaging.kafka;

import com.homebanking.messaging.InvalidMessageException;
import org.springframework.kafka.listener.ExceptionClassifier;
import org.springframework.kafka.retrytopic.DestinationTopicResolver;
import org.springframework.kafka.retrytopic.RetryTopicComponentFactory;
import org.springframework.kafka.support.serializer.DeserializationException;

/**
 * Makes {@link InvalidMessageException} (and deserialization errors, already a Spring Kafka default) non-retryable for
 * every {@code @RetryableTopic} listener, even one that doesn't use {@link HomebankingRetryableTopic} (D-07).
 */
public class NonRetryableExceptionsComponentFactory extends RetryTopicComponentFactory {

    @Override
    public DestinationTopicResolver destinationTopicResolver() {
        DestinationTopicResolver resolver = super.destinationTopicResolver();
        if (resolver instanceof ExceptionClassifier classifier) {
            classifier.addNotRetryableExceptions(InvalidMessageException.class, DeserializationException.class);
        }
        return resolver;
    }
}
