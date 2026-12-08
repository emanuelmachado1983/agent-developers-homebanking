package com.homebanking.messaging.it.safety;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.KafkaListener;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** A listener without any retry annotation (global settings, D-13) that records what it receives. */
@Configuration(proxyBeanMethods = false)
public class SafetyListenerConfig {

    /** What the listener observed for one record. */
    public record Seen(String key, String messageId, String mdcMessageId, String mdcCorrelationId) {
    }

    public static final List<Seen> RECEIVED = new CopyOnWriteArrayList<>();

    @Bean
    SafetyListener safetyListener() {
        return new SafetyListener();
    }

    public static class SafetyListener {

        @KafkaListener(topics = SafetyNetsTestApplication.TOPIC, groupId = "it-safety")
        void listen(ConsumerRecord<String, Object> record) {
            RECEIVED.add(new Seen(record.key(), header(record, "messageId"), MDC.get("messageId"),
                    MDC.get("correlationId")));
        }
    }

    static String header(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null || header.value() == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
