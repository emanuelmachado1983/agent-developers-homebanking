package com.homebanking.messaging.it.safety;

import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafkaRetryTopic;

/** H-7: a service that enables its own retry-topic configuration with {@code @EnableKafkaRetryTopic}. */
@Configuration(proxyBeanMethods = false)
@EnableKafkaRetryTopic
public class EnableKafkaRetryTopicConfig {
}
