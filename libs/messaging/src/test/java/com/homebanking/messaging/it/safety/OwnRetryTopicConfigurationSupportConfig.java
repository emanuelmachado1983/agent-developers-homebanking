package com.homebanking.messaging.it.safety;

import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.retrytopic.RetryTopicConfigurationSupport;

/** H-7: a service-level {@link RetryTopicConfigurationSupport}, which would replace the library's. */
@Configuration(proxyBeanMethods = false)
public class OwnRetryTopicConfigurationSupportConfig extends RetryTopicConfigurationSupport {
}
