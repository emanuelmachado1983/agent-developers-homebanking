package com.homebanking.messaging.autoconfigure;

import com.homebanking.messaging.kafka.CorrelationRecordInterceptor;
import com.homebanking.messaging.kafka.LibraryRecordInterceptors;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.SmartLifecycle;
import org.springframework.core.env.Environment;
import org.springframework.kafka.config.AbstractKafkaListenerContainerFactory;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.AbstractMessageListenerContainer;
import org.springframework.kafka.listener.BatchMessageListener;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.listener.RecordInterceptor;
import org.springframework.kafka.retrytopic.RetryTopicBeanNames;
import org.springframework.kafka.retrytopic.RetryTopicConfigurationSupport;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * H-7: the application fails at startup when a service would silently disable the library's Kafka safety nets
 * (docs/ARCHITECTURE.md, "No Kafka transactions"):
 * <ul>
 *     <li>Kafka transactions: {@code spring.kafka.producer.transaction-id-prefix} is set, or a transactional
 *     {@link ProducerFactory} is declared (atomicity comes from the outbox);</li>
 *     <li>a service-level retry-topic configuration ({@link RetryTopicConfigurationSupport} subclass,
 *     {@code @EnableKafkaRetryTopic} or its own {@code retryTopicConfigurer} bean) replaces the library's one (the
 *     D-07 non-retryable exceptions and the D-16 DLT logging would be lost);</li>
 *     <li>a listener container whose record interceptor does not include {@link CorrelationRecordInterceptor}
 *     (correlation id, tombstones, messageId validation);</li>
 *     <li>a batch listener (H-11): it would bypass the record interceptors.</li>
 * </ul>
 * A service's own {@link RecordInterceptor} is not an error: it is chained with the library's one (see
 * {@link LibraryRecordInterceptors}) on every listener container factory. Startup fails only if a container ends up
 * without the library's interceptor anyway (e.g. one replaced on the container itself).
 */
final class KafkaSafetyNets {

    static final String TRANSACTION_ID_PREFIX = "spring.kafka.producer.transaction-id-prefix";

    private KafkaSafetyNets() {
    }

    private static IllegalStateException failure(String problem, String fix) {
        return new IllegalStateException("libs/messaging (H-7): " + problem + ". " + fix
                + " See docs/ARCHITECTURE.md, Messaging reliability, item 6.");
    }

    /** Fails before any bean is created when Kafka transactions are configured by property. */
    static final class NoKafkaTransactionsCheck implements BeanFactoryPostProcessor {

        private final Environment environment;

        NoKafkaTransactionsCheck(Environment environment) {
            this.environment = environment;
        }

        @Override
        public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
            if (Binder.get(environment).bind(TRANSACTION_ID_PREFIX, String.class).isBound()) {
                throw failure("Kafka transactions are not supported, but '" + TRANSACTION_ID_PREFIX + "' is set",
                        "Remove the property: atomicity comes from the transactional outbox.");
            }
        }
    }

    /**
     * Makes every listener container factory use the library's record interceptor, chained with the one it already
     * has (if any) instead of replacing it.
     */
    static final class InterceptorChainingPostProcessor implements BeanPostProcessor {

        @Override
        @SuppressWarnings({"unchecked", "rawtypes"})
        public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
            if (bean instanceof AbstractKafkaListenerContainerFactory factory) {
                RecordInterceptor<Object, Object> current = factory.getRecordInterceptor();
                if (!LibraryRecordInterceptors.includesLibrary(current)) {
                    factory.setRecordInterceptor(LibraryRecordInterceptors.withLibrary(current));
                }
            }
            return bean;
        }
    }

    /**
     * Verifies the safety nets once every bean (and every listener container) exists and before any container,
     * the outbox relay or any other lifecycle bean starts: it runs in the lowest phase.
     */
    static final class Verifier implements SmartLifecycle {

        private final ListableBeanFactory beanFactory;
        private final ObjectProvider<KafkaListenerEndpointRegistry> registry;
        private volatile boolean running;

        Verifier(ListableBeanFactory beanFactory, ObjectProvider<KafkaListenerEndpointRegistry> registry) {
            this.beanFactory = beanFactory;
            this.registry = registry;
        }

        @Override
        public void start() {
            verifyNoTransactionalProducerFactory();
            verifyLibraryRetryTopicConfiguration();
            Collection<MessageListenerContainer> containers = listenerContainers();
            verifyNoBatchListeners(containers);
            verifyRecordInterceptors(containers);
            running = true;
        }

        private Collection<MessageListenerContainer> listenerContainers() {
            KafkaListenerEndpointRegistry endpointRegistry = registry.getIfAvailable();
            Collection<MessageListenerContainer> containers = new ArrayList<>();
            if (endpointRegistry != null) {
                containers.addAll(endpointRegistry.getAllListenerContainers());
            } else {
                containers.addAll(beanFactory.getBeansOfType(MessageListenerContainer.class, false, false).values());
            }
            return containers;
        }

        /**
         * H-11: batch listeners are not supported. They never run the record interceptor (correlation id, tombstones,
         * messageId validation) and the non-blocking retries/DLT work per record. Checked on the listener factories
         * ({@code spring.kafka.listener.type=batch} or {@code setBatchListener(true)}) and on every container
         * ({@code @KafkaListener(batch = "true")} or a container with a {@link BatchMessageListener}).
         */
        private void verifyNoBatchListeners(Collection<MessageListenerContainer> containers) {
            @SuppressWarnings("rawtypes")
            Map<String, AbstractKafkaListenerContainerFactory> factories =
                    beanFactory.getBeansOfType(AbstractKafkaListenerContainerFactory.class, false, false);
            factories.forEach((name, factory) -> {
                if (Boolean.TRUE.equals(factory.isBatchListener())) {
                    throw batchFailure("listener container factory '" + name + "' is configured for batch listeners");
                }
            });
            for (MessageListenerContainer container : containers) {
                Object listener = container.getContainerProperties().getMessageListener();
                if (listener instanceof BatchMessageListener<?, ?>) {
                    throw batchFailure("listener container '" + container.getListenerId() + "' runs a batch listener");
                }
            }
        }

        private static IllegalStateException batchFailure(String problem) {
            return new IllegalStateException("libs/messaging (H-11): " + problem + ", but batch listeners are not "
                    + "supported (they bypass the record interceptors). Use a record listener (one record per call) "
                    + "and remove 'spring.kafka.listener.type=batch' / batch = \"true\".");
        }

        private void verifyNoTransactionalProducerFactory() {
            @SuppressWarnings("rawtypes")
            Map<String, ProducerFactory> factories = beanFactory.getBeansOfType(ProducerFactory.class, false, false);
            factories.forEach((name, factory) -> {
                if (factory.transactionCapable()) {
                    throw failure("Kafka transactions are not supported, but producer factory '" + name
                                    + "' is transactional",
                            "Do not set a transaction id prefix: atomicity comes from the transactional outbox.");
                }
            });
        }

        private void verifyLibraryRetryTopicConfiguration() {
            Map<String, RetryTopicConfigurationSupport> supports =
                    beanFactory.getBeansOfType(RetryTopicConfigurationSupport.class, false, false);
            List<String> foreign = supports.entrySet().stream()
                    .filter(e -> !(e.getValue() instanceof MessagingAutoConfiguration.RetryTopicDefaultsConfiguration))
                    .map(Map.Entry::getKey)
                    .toList();
            if (!foreign.isEmpty() || supports.isEmpty()
                    || !beanFactory.containsBean(RetryTopicBeanNames.RETRY_TOPIC_CONFIGURER_BEAN_NAME)) {
                throw failure("the retry-topic configuration of libs/messaging was replaced"
                                + (foreign.isEmpty() ? "" : " by " + foreign)
                                + " (a RetryTopicConfigurationSupport subclass, @EnableKafkaRetryTopic or a '"
                                + RetryTopicBeanNames.RETRY_TOPIC_CONFIGURER_BEAN_NAME + "' bean)",
                        "Remove it: the library's configuration provides the D-02 retries, the non-retryable "
                                + "invalid messages (D-07) and the DLT logging (D-16). Use @RetryableTopic or a "
                                + "topic-filtered RetryTopicConfiguration bean to change retry settings.");
            }
        }

        private void verifyRecordInterceptors(Collection<MessageListenerContainer> containers) {
            for (MessageListenerContainer container : containers) {
                RecordInterceptor<?, ?> interceptor = container instanceof AbstractMessageListenerContainer<?, ?> c
                        ? c.getRecordInterceptor()
                        : null;
                if (!LibraryRecordInterceptors.includesLibrary(interceptor)) {
                    throw failure("listener container '" + container.getListenerId() + "' runs without the "
                                    + "library's record interceptor (" + CorrelationRecordInterceptor.class.getSimpleName()
                                    + ")",
                            "Do not replace the record interceptor of a container or factory: declare your "
                                    + "RecordInterceptor as a bean (it is chained with the library's one) or wrap "
                                    + "both in a CompositeRecordInterceptor.");
                }
            }
        }

        @Override
        public void stop() {
            running = false;
        }

        @Override
        public boolean isRunning() {
            return running;
        }

        @Override
        public int getPhase() {
            return Integer.MIN_VALUE;
        }
    }
}
