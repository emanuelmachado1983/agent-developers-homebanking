package com.homebanking.messaging.autoconfigure;

import com.homebanking.messaging.correlation.CorrelationIdFilter;
import com.homebanking.messaging.idempotency.IdempotencyGuard;
import com.homebanking.messaging.kafka.CorrelationIdProducerInterceptor;
import com.homebanking.messaging.kafka.CorrelationRecordInterceptor;
import com.homebanking.messaging.kafka.EnvelopeDeserializer;
import com.homebanking.messaging.kafka.EnvelopeSerializer;
import com.homebanking.messaging.kafka.NonRetryableExceptionsComponentFactory;
import com.homebanking.messaging.outbox.OutboxRelay;
import com.homebanking.messaging.outbox.OutboxWriter;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.kafka.autoconfigure.DefaultKafkaConsumerFactoryCustomizer;
import org.springframework.boot.kafka.autoconfigure.DefaultKafkaProducerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.RecordInterceptor;
import org.springframework.kafka.retrytopic.RetryTopicComponentFactory;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Wires the messaging library into a service: outbox writer + relay, idempotency guard, envelope (de)serializers,
 * correlation id propagation (servlet filter, producer and record interceptors) and retry/DLT defaults.
 */
@AutoConfiguration
@EnableConfigurationProperties(MessagingProperties.class)
@Import(MessagingEntityPackages.class)
public class MessagingAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    OutboxWriter outboxWriter(EntityManagerFactory entityManagerFactory, ObjectProvider<JsonMapper> jsonMapper,
                              ObjectProvider<Clock> clock) {
        return new OutboxWriter(sharedEntityManager(entityManagerFactory), mapper(jsonMapper), clock(clock));
    }

    @Bean
    @ConditionalOnMissingBean
    OutboxRelay outboxRelay(EntityManagerFactory entityManagerFactory, PlatformTransactionManager transactionManager,
                            KafkaTemplate<Object, Object> kafkaTemplate, ObjectProvider<JsonMapper> jsonMapper,
                            ObjectProvider<Clock> clock, MessagingProperties properties) {
        MessagingProperties.Relay relay = properties.outbox().relay();
        return new OutboxRelay(sharedEntityManager(entityManagerFactory), new TransactionTemplate(transactionManager),
                kafkaTemplate, mapper(jsonMapper), clock(clock), relay.interval(), relay.sendTimeout(),
                relay.batchSize()) {
            @Override
            public boolean isAutoStartup() {
                return relay.enabled();
            }
        };
    }

    @Bean
    @ConditionalOnMissingBean
    IdempotencyGuard idempotencyGuard(EntityManagerFactory entityManagerFactory, ObjectProvider<Clock> clock) {
        return new IdempotencyGuard(sharedEntityManager(entityManagerFactory), clock(clock));
    }

    /** String keys, envelope values, correlation id interceptor (appended to any configured interceptors). */
    @Bean
    DefaultKafkaProducerFactoryCustomizer messagingProducerFactoryCustomizer(ObjectProvider<JsonMapper> jsonMapper) {
        JsonMapper mapper = mapper(jsonMapper);
        return anyFactory -> {
            DefaultKafkaProducerFactory<String, Object> factory = typed(anyFactory);
            factory.setKeySerializerSupplier(StringSerializer::new);
            factory.setValueSerializerSupplier(() -> new EnvelopeSerializer(mapper));
            List<String> interceptors = classNames(
                    factory.getConfigurationProperties().get(ProducerConfig.INTERCEPTOR_CLASSES_CONFIG));
            String correlation = CorrelationIdProducerInterceptor.class.getName();
            if (!interceptors.contains(correlation)) {
                interceptors.add(correlation);
            }
            factory.updateConfigs(Map.of(ProducerConfig.INTERCEPTOR_CLASSES_CONFIG, String.join(",", interceptors)));
        };
    }

    /** String keys; values by {@code messageType} header, deserialization errors handled (→ DLT, no retries). */
    @Bean
    DefaultKafkaConsumerFactoryCustomizer messagingConsumerFactoryCustomizer(ObjectProvider<JsonMapper> jsonMapper) {
        JsonMapper mapper = mapper(jsonMapper);
        return anyFactory -> {
            DefaultKafkaConsumerFactory<String, Object> factory = typed(anyFactory);
            factory.setKeyDeserializerSupplier(StringDeserializer::new);
            factory.setValueDeserializerSupplier(() -> new ErrorHandlingDeserializer<>(new EnvelopeDeserializer(mapper)));
        };
    }

    @Bean
    @ConditionalOnMissingBean
    RecordInterceptor<Object, Object> correlationRecordInterceptor() {
        return new CorrelationRecordInterceptor();
    }

    @Bean
    @ConditionalOnMissingBean
    RetryTopicComponentFactory messagingRetryTopicComponentFactory() {
        return new NonRetryableExceptionsComponentFactory();
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    static class ServletCorrelationConfiguration {

        @Bean
        @ConditionalOnMissingBean
        CorrelationIdFilter correlationIdFilter() {
            return new CorrelationIdFilter();
        }
    }

    @SuppressWarnings("unchecked")
    private static DefaultKafkaProducerFactory<String, Object> typed(DefaultKafkaProducerFactory<?, ?> factory) {
        return (DefaultKafkaProducerFactory<String, Object>) factory;
    }

    @SuppressWarnings("unchecked")
    private static DefaultKafkaConsumerFactory<String, Object> typed(DefaultKafkaConsumerFactory<?, ?> factory) {
        return (DefaultKafkaConsumerFactory<String, Object>) factory;
    }

    private static EntityManager sharedEntityManager(EntityManagerFactory entityManagerFactory) {
        return SharedEntityManagerCreator.createSharedEntityManager(entityManagerFactory);
    }

    private static JsonMapper mapper(ObjectProvider<JsonMapper> jsonMapper) {
        return jsonMapper.getIfAvailable(JsonMapper::new);
    }

    private static Clock clock(ObjectProvider<Clock> clock) {
        return clock.getIfAvailable(Clock::systemUTC);
    }

    private static List<String> classNames(Object configured) {
        List<String> names = new ArrayList<>();
        if (configured instanceof String value) {
            Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).forEach(names::add);
        } else if (configured instanceof Class<?> type) {
            names.add(type.getName());
        } else if (configured instanceof Collection<?> values) {
            values.forEach(v -> names.add(v instanceof Class<?> type ? type.getName() : String.valueOf(v).trim()));
        }
        return names;
    }
}
