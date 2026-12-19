package com.homebanking.accounts.config;

import com.homebanking.accounts.adapter.in.messaging.ReplyTopicsProperties;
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
    NewTopic accountsEventsTopic() {
        return TopicDefaults.producedTopic(Topics.ACCOUNTS_EVENTS);
    }

    @Bean
    NewTopic transfersRepliesTopic() {
        return TopicDefaults.producedTopic(Topics.TRANSFERS_REPLIES);
    }

    @Bean
    NewTopic fixedDepositsRepliesTopic() {
        return TopicDefaults.producedTopic(ReplyTopicsProperties.FIXED_DEPOSITS_REPLIES);
    }

    @Bean
    NewTopic paymentsRepliesTopic() {
        return TopicDefaults.producedTopic(ReplyTopicsProperties.PAYMENTS_REPLIES);
    }

    @Bean
    NewTopic loansRepliesTopic() {
        return TopicDefaults.producedTopic(ReplyTopicsProperties.LOANS_REPLIES);
    }

    @Bean
    NewTopic cardsRepliesTopic() {
        return TopicDefaults.producedTopic(ReplyTopicsProperties.CARDS_REPLIES);
    }
}
