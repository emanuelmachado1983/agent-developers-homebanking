package com.homebanking.testing.kafka;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.test.EmbeddedKafkaBroker;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

/**
 * Assertions about records that reached a dead-letter topic ({@code <topic>-dlt}, docs/CONVENTIONS.md).
 * <pre>{@code
 * try (KafkaTestConsumer dlt = KafkaTestConsumer.forTopics(broker, "accounts.commands-dlt")) {
 *     KafkaTestProducer.send(broker, "accounts.commands", key, invalidJson, envelope);
 *     ConsumerRecord<String, String> dead = dlt.awaitRecord(key, Duration.ofSeconds(30));
 *     DeadLetterAssertions.assertReachedDltWithoutRetries(broker, "accounts.commands", key, dead);
 * }
 * }</pre>
 */
public final class DeadLetterAssertions {

    /** Header Spring Kafka adds when a non-blocking retry endpoint forwards a record (retry topic or DLT). */
    public static final String ORIGINAL_TOPIC_HEADER = "kafka_original-topic";

    private DeadLetterAssertions() {
    }

    /**
     * The record that reached the DLT failed on the main topic and was never forwarded to a retry topic:
     * <ul>
     *     <li>its {@code kafka_original-topic} header is the main topic (every value of it, there must be one);</li>
     *     <li>every retry topic of the main topic (there must be at least one, so the check is not vacuous), read to
     *     its end offsets <em>now</em>, i.e. after the DLT record arrived, has no record with that key. A retry hop
     *     always happens before the DLT write, so it would be there.</li>
     * </ul>
     *
     * @throws AssertionError if any of the above does not hold
     */
    public static void assertReachedDltWithoutRetries(EmbeddedKafkaBroker broker, String mainTopic, String key,
                                                      ConsumerRecord<?, ?> dead) {
        List<String> originalTopics = KafkaTestConsumer.headerValues(dead, ORIGINAL_TOPIC_HEADER);
        if (originalTopics.isEmpty() || !originalTopics.stream().allMatch(mainTopic::equals)) {
            throw new AssertionError("Expected the DLT record's " + ORIGINAL_TOPIC_HEADER + " header to be "
                    + mainTopic + " but was " + originalTopics);
        }
        List<String> retryTopics = retryTopicsOf(broker, mainTopic);
        if (retryTopics.isEmpty()) {
            throw new AssertionError("No retry topics of " + mainTopic + " exist: cannot prove there were no retries");
        }
        try (KafkaTestConsumer retry = KafkaTestConsumer.forTopics(broker, retryTopics)) {
            long retried = retry.drainToEnd().stream().filter(r -> key.equals(r.key())).count();
            if (retried > 0) {
                throw new AssertionError("Expected no retries, but " + retried + " record(s) with key " + key
                        + " were sent to " + retryTopics);
            }
        }
    }

    /**
     * Retry topics derived from a main topic that exist on the broker: {@code <topic>-retry}, {@code <topic>-retry-N}
     * and the same with a {@code custom-} prefix in the suffix, sorted by name.
     */
    public static List<String> retryTopicsOf(EmbeddedKafkaBroker broker, String mainTopic) {
        Pattern retry = Pattern.compile(Pattern.quote(mainTopic) + "-(custom-)?retry(-\\d+)?");
        try (AdminClient admin = AdminClient.create(
                Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString()))) {
            return admin.listTopics().names().get(30, TimeUnit.SECONDS).stream()
                    .filter(name -> retry.matcher(name).matches())
                    .sorted()
                    .toList();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while listing topics", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("Could not list topics", e);
        }
    }
}
