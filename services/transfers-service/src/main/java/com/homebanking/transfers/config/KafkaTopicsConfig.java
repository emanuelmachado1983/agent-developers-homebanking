package com.homebanking.transfers.config;

import com.homebanking.contracts.Topics;
import com.homebanking.messaging.kafka.TopicDefaults;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Topics this service produces (docs/EVENTS.md): 3 partitions, replication factor 1.
 */
@Configuration(proxyBeanMethods = false)
public class KafkaTopicsConfig {

    @Bean
    NewTopic accountsCommandsTopic() {
        return TopicDefaults.producedTopic(Topics.ACCOUNTS_COMMANDS);
    }

    @Bean
    NewTopic transfersEventsTopic() {
        return TopicDefaults.producedTopic(Topics.TRANSFERS_EVENTS);
    }
}
