package com.homebanking.messaging.it;

import com.homebanking.messaging.it.safety.BatchListenerConfig;
import com.homebanking.messaging.it.safety.SafetyListenerConfig;
import com.homebanking.messaging.it.safety.SafetyNetsTestApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.condition.EmbeddedKafkaCondition;
import org.springframework.kafka.test.context.EmbeddedKafka;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * H-11: batch listeners are not supported (they bypass the record interceptors): the application fails at startup
 * if a service declares one, either on a listener ({@code batch = "true"}) or for every listener
 * ({@code spring.kafka.listener.type=batch}). The same setup with record listeners starts.
 */
@EmbeddedKafka(partitions = 1, topics = SafetyNetsTestApplication.TOPIC,
        brokerProperties = {"group.initial.rebalance.delay.ms=0", "offsets.topic.num.partitions=1"})
class BatchListenerStartupTest {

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

    private static void assertFailsToStartMentioningBatch(List<Class<?>> configurations, String... properties) {
        assertThatThrownBy(() -> {
            try (ConfigurableApplicationContext ignored = app(configurations, properties).run()) {
                // started: the assertion below fails
            }
        }).as("the application must fail at startup").satisfies(e -> {
            StringBuilder messages = new StringBuilder();
            for (Throwable t = e; t != null && messages.length() < 20_000; t = t.getCause() == t ? null : t.getCause()) {
                messages.append(t.getMessage()).append('\n');
            }
            assertThat(messages.toString()).as("the startup error names the problem").containsIgnoringCase("batch");
        });
    }

    // H-11 baseline
    @Test
    void recordListener_starts() {
        assertStarts(List.of(SafetyListenerConfig.class));
    }

    // H-11
    @Test
    void batchListenerOnAListener_failsAtStartup() {
        assertFailsToStartMentioningBatch(List.of(BatchListenerConfig.class));
    }

    // H-11
    @Test
    void batchListenerTypeByProperty_failsAtStartup() {
        assertFailsToStartMentioningBatch(List.of(SafetyListenerConfig.class), "spring.kafka.listener.type=batch");
    }
}
