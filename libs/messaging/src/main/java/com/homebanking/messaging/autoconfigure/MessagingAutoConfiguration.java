package com.homebanking.messaging.autoconfigure;

import com.homebanking.messaging.InvalidMessageException;
import com.homebanking.messaging.correlation.CorrelationIdFilter;
import com.homebanking.messaging.idempotency.IdempotencyGuard;
import com.homebanking.messaging.kafka.CorrelationIdProducerInterceptor;
import com.homebanking.messaging.kafka.CorrelationRecordInterceptor;
import com.homebanking.messaging.kafka.DltLoggingRecovererFactory;
import com.homebanking.messaging.kafka.EnvelopeDeserializer;
import com.homebanking.messaging.kafka.EnvelopeSerializer;
import com.homebanking.messaging.kafka.RetryDefaults;
import com.homebanking.messaging.kafka.TopicDefaults;
import com.homebanking.messaging.outbox.OutboxRelay;
import com.homebanking.messaging.outbox.OutboxWriter;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.ApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.core.env.Environment;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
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
import org.springframework.kafka.retrytopic.RetryTopicBeanNames;
import org.springframework.kafka.retrytopic.RetryTopicComponentFactory;
import org.springframework.kafka.retrytopic.RetryTopicConfiguration;
import org.springframework.kafka.retrytopic.RetryTopicConfigurationBuilder;
import org.springframework.kafka.retrytopic.RetryTopicConfigurationSupport;
import org.springframework.kafka.retrytopic.RetryTopicSchedulerWrapper;
import org.springframework.kafka.retrytopic.TopicSuffixingStrategy;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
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
 * <p>
 * Invalid messages never reach a listener and go straight to {@code <topic>-dlt}: undeserializable payloads, unknown
 * or missing {@code messageType}, null/missing required fields (D-14), duplicate JSON keys (H-9), amounts not in the
 * {@code ^[0-9]+\.[0-9]{2}$} string format (D-12, D-15), tombstones (H-3) and a {@code messageId} that is not a UUID
 * (H-6). Every record sent to a DLT is logged at ERROR without payload (D-16).
 * <p>
 * Startup fails if a service disables these safety nets (Kafka transactions, its own retry-topic configuration, a
 * listener container without the library's record interceptor): see {@link KafkaSafetyNets} (H-7).
 * <p>
 * <strong>Warning:</strong> a service-level {@code RetryTopicConfiguration} bean <em>without a topic filter</em>
 * (no {@code includeTopic(s)} / {@code excludeTopic(s)}) matches every topic and, being registered before this
 * library's global one, <strong>replaces the global D-02/D-13 settings for every listener</strong> of that service
 * (attempts, back-off, suffixes and the non-retryable exceptions). Always restrict a service-level
 * {@code RetryTopicConfiguration} to the topics it is meant for, or use {@code @RetryableTopic} on the listener.
 */
@AutoConfiguration
@EnableConfigurationProperties(MessagingProperties.class)
@Import(MessagingEntityPackages.class)
public class MessagingAutoConfiguration {

    /** Name of the global retry/DLT configuration bean (D-13). */
    public static final String GLOBAL_RETRY_TOPIC_CONFIGURATION = "homebankingRetryTopicConfiguration";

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
                relay.batchSize(), relay.failureThreshold(), relay.enabled());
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

    /**
     * The library's record interceptor, used by Spring Boot's listener container factory when it is the only
     * {@code RecordInterceptor} bean. When a service declares its own, it is chained with the library's one on every
     * listener container factory instead ({@link KafkaSafetyNets.InterceptorChainingPostProcessor}, H-7).
     */
    @Bean
    @ConditionalOnMissingBean
    RecordInterceptor<Object, Object> correlationRecordInterceptor() {
        return new CorrelationRecordInterceptor();
    }

    /** H-7: fails before any bean is created if {@code spring.kafka.producer.transaction-id-prefix} is set. */
    @Bean
    static BeanFactoryPostProcessor homebankingNoKafkaTransactionsCheck(Environment environment) {
        return new KafkaSafetyNets.NoKafkaTransactionsCheck(environment);
    }

    /** H-7: every listener container factory runs the library's record interceptor (chained with the service's). */
    @Bean
    static BeanPostProcessor homebankingRecordInterceptorChaining() {
        return new KafkaSafetyNets.InterceptorChainingPostProcessor();
    }

    /** H-7: fails at startup, before any listener or the relay starts, if a safety net was disabled. */
    @Bean
    SmartLifecycle homebankingKafkaSafetyNetsVerifier(ApplicationContext applicationContext,
                                                      ObjectProvider<KafkaListenerEndpointRegistry> registry) {
        return new KafkaSafetyNets.Verifier(applicationContext, registry);
    }

    /**
     * D-13: the D-02 retry/DLT settings for every {@code @KafkaListener} without any annotation. Spring Kafka uses a
     * {@code RetryTopicConfiguration} bean for a listener that has no {@code @RetryableTopic} (an annotation always
     * wins, so a listener can override these settings with its own {@code @RetryableTopic}). When several beans match
     * a topic the first registered wins, so a service's own topic-specific bean takes precedence over this one.
     */
    @Bean(name = GLOBAL_RETRY_TOPIC_CONFIGURATION)
    @ConditionalOnMissingBean(name = GLOBAL_RETRY_TOPIC_CONFIGURATION)
    RetryTopicConfiguration homebankingRetryTopicConfiguration(KafkaTemplate<Object, Object> kafkaTemplate) {
        return RetryTopicConfigurationBuilder.newInstance()
                .maxAttempts(Integer.parseInt(RetryDefaults.ATTEMPTS))
                .exponentialBackoff(RetryDefaults.INITIAL_DELAY_MS, RetryDefaults.MULTIPLIER, RetryDefaults.MAX_DELAY_MS)
                .setTopicSuffixingStrategy(TopicSuffixingStrategy.SUFFIX_WITH_INDEX_VALUE)
                .retryTopicSuffix(RetryDefaults.RETRY_TOPIC_SUFFIX)
                .dltSuffix(RetryDefaults.DLT_TOPIC_SUFFIX)
                .autoCreateTopicsWith(TopicDefaults.PARTITIONS, (short) TopicDefaults.REPLICAS)
                .notRetryOn(List.of(InvalidMessageException.class, DeserializationException.class))
                .traversingCauses()
                .create(kafkaTemplate);
    }

    /**
     * Global non-blocking retry settings for every retryable listener (global {@code RetryTopicConfiguration} bean,
     * {@link com.homebanking.messaging.kafka.HomebankingRetryableTopic} or a plain {@code @RetryableTopic}):
     * {@link InvalidMessageException} and deserialization errors are fatal, so they go straight to the DLT (D-07).
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnMissingBean(name = RetryTopicBeanNames.RETRY_TOPIC_CONFIGURER_BEAN_NAME)
    static class RetryTopicDefaultsConfiguration extends RetryTopicConfigurationSupport {

        @Override
        protected void manageNonBlockingFatalExceptions(List<Class<? extends Throwable>> nonBlockingFatalExceptions) {
            for (Class<? extends Throwable> fatal : List.of(InvalidMessageException.class, DeserializationException.class)) {
                if (!nonBlockingFatalExceptions.contains(fatal)) {
                    nonBlockingFatalExceptions.add(fatal);
                }
            }
        }

        /**
         * D-16: every record sent to a DLT by any retryable listener is logged at ERROR (no payload). Spring Kafka
         * takes the component factory only from this method (a {@code RetryTopicComponentFactory} bean is ignored), so
         * it applies as long as this configuration is the application's retry-topic configuration, which
         * {@link KafkaSafetyNets} enforces at startup (H-7).
         */
        @Override
        protected RetryTopicComponentFactory createComponentFactory() {
            return new DltLoggingRecovererFactory.ComponentFactory();
        }

        /** Scheduler for the retry-topic back-off (required when extending RetryTopicConfigurationSupport). */
        @Bean(name = RetryTopicBeanNames.DEFAULT_SCHEDULER_WRAPPER_BEAN_NAME)
        @ConditionalOnMissingBean(RetryTopicSchedulerWrapper.class)
        RetryTopicSchedulerWrapper retryTopicSchedulerWrapper() {
            ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
            scheduler.setThreadNamePrefix("retry-topic-");
            return new RetryTopicSchedulerWrapper(scheduler);
        }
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
