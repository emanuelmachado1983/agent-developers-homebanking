package com.homebanking.messaging.it;

import com.homebanking.messaging.it.safety.ContainerInterceptorReplacedConfig;
import com.homebanking.messaging.it.safety.EnableKafkaRetryTopicConfig;
import com.homebanking.messaging.it.safety.OwnRetryTopicConfigurationSupportConfig;
import com.homebanking.messaging.it.safety.RetrySchedulerConfig;
import com.homebanking.messaging.it.safety.SafetyListenerConfig;
import com.homebanking.messaging.it.safety.SafetyNetsTestApplication;
import com.homebanking.messaging.it.safety.ServiceRecordInterceptorConfig;
import com.homebanking.testing.kafka.DeadLetterAssertions;
import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.condition.EmbeddedKafkaCondition;
import org.springframework.kafka.test.context.EmbeddedKafka;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * H-7: the application fails at startup if a service would silently disable the library's Kafka safety nets: Kafka
 * transactions ({@code spring.kafka.producer.transaction-id-prefix}), a service-level retry-topic configuration
 * ({@code RetryTopicConfigurationSupport} / {@code @EnableKafkaRetryTopic}), or a listener container whose record
 * interceptor does not include the library's. A service that only declares its own {@code RecordInterceptor} bean
 * starts, and both interceptors run, the library's first: its checks (tombstone H-3, messageId H-6, correlation id
 * H-2) still apply.
 * <p>
 * Each case starts its own small application (only the messaging library plus the given configuration) against an
 * embedded broker, so a failure is the case under test and not a missing piece of the setup: the same setup without
 * the offending piece starts (baseline tests).
 */
@EmbeddedKafka(partitions = 1, topics = SafetyNetsTestApplication.TOPIC,
        brokerProperties = {"group.initial.rebalance.delay.ms=0", "offsets.topic.num.partitions=1"})
class KafkaSafetyNetsStartupTest {

    private static final Duration KAFKA_TIMEOUT = Duration.ofSeconds(120);
    private static final Pattern UUID_FORMAT =
            Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");

    private static EmbeddedKafkaBroker broker() {
        return EmbeddedKafkaCondition.getBroker();
    }

    private static SpringApplicationBuilder app(List<Class<?>> configurations, String... properties) {
        List<Class<?>> sources = new ArrayList<>();
        sources.add(SafetyNetsTestApplication.class);
        sources.addAll(configurations);
        List<String> props = new ArrayList<>(List.of(
                "spring.kafka.bootstrap-servers=" + broker().getBrokersAsString(),
                "spring.main.web-application-type=none"));
        props.addAll(List.of(properties));
        return new SpringApplicationBuilder(sources.toArray(Class<?>[]::new))
                .profiles("test")
                .properties(props.toArray(String[]::new));
    }

    private static void assertStarts(List<Class<?>> configurations, String... properties) {
        try (ConfigurableApplicationContext context = app(configurations, properties).run()) {
            assertThat(context.isRunning()).isTrue();
        }
    }

    /**
     * The application fails to start with an explicit fail-fast error (an {@link IllegalStateException} as the root
     * cause) that names the problem, not with an incidental error of the setup (missing bean, ...).
     */
    private static void assertFailsToStart(List<Class<?>> configurations, String problemKeyword, String... properties) {
        assertThatThrownBy(() -> {
            try (ConfigurableApplicationContext ignored = app(configurations, properties).run()) {
                // started: the assertion below fails
            }
        }).as("the application must fail at startup")
                .satisfies(e -> {
                    Throwable root = rootCause(e);
                    assertThat(root).as("explicit fail-fast error, not an incidental one").isInstanceOf(IllegalStateException.class);
                    assertThat(root.getMessage()).as("the startup error names the problem")
                            .containsIgnoringCase(problemKeyword);
                });
    }

    private static Throwable rootCause(Throwable e) {
        Throwable root = e;
        for (int depth = 0; depth < 100 && root.getCause() != null && root.getCause() != root; depth++) {
            root = root.getCause();
        }
        return root;
    }

    // H-7 baseline: the library alone, with a listener, and with a TaskScheduler (used by the retry cases) start
    @Test
    void libraryAlone_andWithAListener_start() {
        assertStarts(List.of());
        assertStarts(List.of(SafetyListenerConfig.class));
        assertStarts(List.of(RetrySchedulerConfig.class, SafetyListenerConfig.class));
    }

    // H-7: Kafka transactions by property -> startup fails
    @Test
    void transactionIdPrefixSet_failsAtStartup() {
        assertFailsToStart(List.of(), "transaction", "spring.kafka.producer.transaction-id-prefix=tx-");
        assertFailsToStart(List.of(SafetyListenerConfig.class), "transaction",
                "spring.kafka.producer.transaction-id-prefix=homebanking-tx-");
    }

    // H-7: a service-level RetryTopicConfigurationSupport -> startup fails
    @Test
    void serviceLevelRetryTopicConfigurationSupport_failsAtStartup() {
        assertFailsToStart(List.of(OwnRetryTopicConfigurationSupportConfig.class, RetrySchedulerConfig.class), "retry");
        assertFailsToStart(List.of(OwnRetryTopicConfigurationSupportConfig.class, RetrySchedulerConfig.class,
                        SafetyListenerConfig.class),
                "retry");
    }

    // H-7: @EnableKafkaRetryTopic in a service -> startup fails
    @Test
    void enableKafkaRetryTopicInService_failsAtStartup() {
        assertFailsToStart(List.of(EnableKafkaRetryTopicConfig.class, RetrySchedulerConfig.class), "retry");
        assertFailsToStart(List.of(EnableKafkaRetryTopicConfig.class, RetrySchedulerConfig.class,
                SafetyListenerConfig.class), "retry");
    }

    // H-7: a listener container whose record interceptor does not include the library's -> startup fails
    @Test
    void containerWithoutTheLibraryRecordInterceptor_failsAtStartup() {
        assertFailsToStart(List.of(ContainerInterceptorReplacedConfig.class, SafetyListenerConfig.class),
                "interceptor");
    }

    // H-7: a service with its own single RecordInterceptor starts; both interceptors run, the library's first, and
    // the library's checks still apply (H-2, H-3, H-6)
    @Test
    void serviceWithItsOwnRecordInterceptor_starts_andBothInterceptorsRun_libraryFirst() {
        String topic = SafetyNetsTestApplication.TOPIC;
        try (ConfigurableApplicationContext context = app(
                List.of(ServiceRecordInterceptorConfig.class, SafetyListenerConfig.class)).run();
             KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker(), topic + "-dlt")) {
            assertThat(context.isRunning()).isTrue();

            // a valid message: the service's interceptor sees it after the library's (MDC already set), the listener
            // gets it; an unsafe correlationId is replaced (H-2)
            String validKey = UUID.randomUUID().toString();
            String validId = UUID.randomUUID().toString();
            KafkaTestProducer.send(broker(), topic, validKey, userRegistered(),
                    KafkaTestProducer.envelope(validId, "UserRegistered.v1", "unsafe correlation\r\nid"));
            await().atMost(KAFKA_TIMEOUT).until(() -> SafetyListenerConfig.RECEIVED.stream()
                    .anyMatch(s -> validKey.equals(s.key())));
            assertThat(ServiceRecordInterceptorConfig.INTERCEPTED)
                    .as("the service's interceptor saw the record, after the library's one set the MDC")
                    .contains(new ServiceRecordInterceptorConfig.Intercepted(topic, validKey, validId));
            SafetyListenerConfig.Seen seen = SafetyListenerConfig.RECEIVED.stream()
                    .filter(s -> validKey.equals(s.key())).findFirst().orElseThrow();
            assertThat(seen.mdcMessageId()).isEqualTo(validId);
            assertThat(seen.mdcCorrelationId()).as("H-2 still applies").matches(UUID_FORMAT);

            // a tombstone (H-3) and a non-UUID messageId (H-6): DLT without retries, listener never called, and the
            // service's interceptor never sees them (the library's runs first and rejects them)
            String tombstoneKey = UUID.randomUUID().toString();
            KafkaTestProducer.send(broker(), topic, tombstoneKey, (byte[]) null,
                    KafkaTestProducer.envelope(UUID.randomUUID().toString(), "UserRegistered.v1",
                            UUID.randomUUID().toString()));
            String badIdKey = UUID.randomUUID().toString();
            KafkaTestProducer.send(broker(), topic, badIdKey, userRegistered(),
                    KafkaTestProducer.envelope("1-1-1-1-1", "UserRegistered.v1", UUID.randomUUID().toString()));

            for (String key : List.of(tombstoneKey, badIdKey)) {
                ConsumerRecord<String, String> dead = dlt.awaitRecord(key, KAFKA_TIMEOUT);
                DeadLetterAssertions.assertReachedDltWithoutRetries(broker(), topic, key, dead);
                assertThat(SafetyListenerConfig.RECEIVED).as("listener never called").noneMatch(s -> key.equals(s.key()));
                assertThat(ServiceRecordInterceptorConfig.INTERCEPTED).as("rejected on the main topic before the service's interceptor")
                        .noneMatch(i -> topic.equals(i.topic()) && key.equals(i.key()));
            }
        }
    }

    private static String userRegistered() {
        return "{\"userId\":\"" + UUID.randomUUID() + "\",\"email\":\"safety@example.com\","
                + "\"fullName\":\"Safety\",\"registeredAt\":\"2026-12-07T10:00:00Z\"}";
    }
}
