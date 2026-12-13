package com.homebanking.fixeddeposits.config;

import com.homebanking.contracts.Topics;
import com.homebanking.messaging.kafka.TopicDefaults;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Topics this service produces (docs/EVENTS.md): 3 partitions, replication factor 1. It publishes no events
 * (D-010-06), only commands on {@code accounts.commands}.
 */
@Configuration(proxyBeanMethods = false)
public class KafkaTopicsConfig {

    @Bean
    NewTopic accountsCommandsTopic() {
        return TopicDefaults.producedTopic(Topics.ACCOUNTS_COMMANDS);
    }
}
