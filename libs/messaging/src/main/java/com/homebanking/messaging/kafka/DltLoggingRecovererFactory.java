package com.homebanking.messaging.kafka;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.retrytopic.DeadLetterPublishingRecovererFactory;
import org.springframework.kafka.retrytopic.DestinationTopic;
import org.springframework.kafka.retrytopic.DestinationTopicResolver;
import org.springframework.kafka.retrytopic.RetryTopicComponentFactory;

/**
 * D-16: the recoverer factory used by every non-blocking retry endpoint (the global {@code RetryTopicConfiguration},
 * {@link HomebankingRetryableTopic} and any plain {@code @RetryableTopic}). Spring Kafka resolves the next destination
 * of a failed record here; when it is a DLT the record is logged by {@link DeadLetterLogger}.
 */
public class DltLoggingRecovererFactory extends DeadLetterPublishingRecovererFactory {

    public DltLoggingRecovererFactory(DestinationTopicResolver destinationTopicResolver) {
        super(destinationTopicResolver);
    }

    @Override
    protected void maybeLogListenerException(Exception e, ConsumerRecord<?, ?> cr, DestinationTopic nextDestination) {
        super.maybeLogListenerException(e, cr, nextDestination);
        if (nextDestination != null && nextDestination.isDltTopic()) {
            DeadLetterLogger.logSentToDlt(cr, nextDestination.getDestinationName(), e);
        }
    }

    /** Component factory that makes the retry-topic infrastructure use {@link DltLoggingRecovererFactory}. */
    public static class ComponentFactory extends RetryTopicComponentFactory {

        @Override
        public DeadLetterPublishingRecovererFactory deadLetterPublishingRecovererFactory(
                DestinationTopicResolver destinationTopicResolver) {
            return new DltLoggingRecovererFactory(destinationTopicResolver);
        }
    }
}
