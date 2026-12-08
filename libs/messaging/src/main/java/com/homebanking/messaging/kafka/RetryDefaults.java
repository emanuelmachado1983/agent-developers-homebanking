package com.homebanking.messaging.kafka;

/**
 * Retry/DLT defaults (ARCHITECTURE.md "Retries and DLT", SPEC-000 D-02): 3 attempts in total (1 + 2 retries),
 * backoff 1 s then 2 s, retry topics {@code <topic>-retry-0}, {@code <topic>-retry-1}, DLT {@code <topic>-dlt}.
 * Applied to every {@code @KafkaListener} by the global {@code RetryTopicConfiguration} bean of the messaging
 * auto-configuration (D-13), and by the optional {@link HomebankingRetryableTopic}.
 */
public final class RetryDefaults {

    public static final String ATTEMPTS = "3";
    public static final long INITIAL_DELAY_MS = 1000;
    public static final double MULTIPLIER = 2.0;
    /** Upper bound of the back-off; never reached with 3 attempts (delays 1 s and 2 s). */
    public static final long MAX_DELAY_MS = 30_000;
    public static final String RETRY_TOPIC_SUFFIX = "-retry";
    public static final String DLT_TOPIC_SUFFIX = "-dlt";
    /** Same value as {@link TopicDefaults#PARTITIONS} (defined once there, H-5); a String for annotation attributes. */
    public static final String PARTITIONS = "" + TopicDefaults.PARTITIONS;
    /** Same value as {@link TopicDefaults#REPLICAS} (defined once there, H-5); a String for annotation attributes. */
    public static final String REPLICATION_FACTOR = "" + TopicDefaults.REPLICAS;

    private RetryDefaults() {
    }
}
