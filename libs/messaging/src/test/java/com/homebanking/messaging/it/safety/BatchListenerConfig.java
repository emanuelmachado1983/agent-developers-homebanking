package com.homebanking.messaging.it.safety;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.KafkaListener;

import java.util.List;

/** H-11: a service that declares a batch listener ({@code batch = "true"}). */
@Configuration(proxyBeanMethods = false)
public class BatchListenerConfig {

    @Bean
    BatchListener batchListener() {
        return new BatchListener();
    }

    public static class BatchListener {

        @KafkaListener(topics = SafetyNetsTestApplication.TOPIC, groupId = "it-batch", batch = "true")
        void listen(List<ConsumerRecord<String, Object>> records) {
            // never called: the application must not start
        }
    }
}
