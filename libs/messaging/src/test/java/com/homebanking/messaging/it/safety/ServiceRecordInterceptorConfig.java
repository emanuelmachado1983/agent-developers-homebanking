package com.homebanking.messaging.it.safety;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.RecordInterceptor;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** H-7: a service that declares its own (single) {@link RecordInterceptor} bean, as a service may do. */
@Configuration(proxyBeanMethods = false)
public class ServiceRecordInterceptorConfig {

    /** What the service's interceptor observed: the topic, the record key and the MDC messageId at that moment. */
    public record Intercepted(String topic, String key, String mdcMessageId) {
    }

    public static final List<Intercepted> INTERCEPTED = new CopyOnWriteArrayList<>();

    @Bean
    RecordInterceptor<Object, Object> serviceRecordInterceptor() {
        return new RecordInterceptor<>() {
            @Override
            public ConsumerRecord<Object, Object> intercept(ConsumerRecord<Object, Object> record,
                                                            Consumer<Object, Object> consumer) {
                INTERCEPTED.add(new Intercepted(record.topic(), String.valueOf(record.key()), MDC.get("messageId")));
                return record;
            }
        };
    }
}
