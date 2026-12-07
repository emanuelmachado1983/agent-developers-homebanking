package com.homebanking.messaging.kafka;

/**
 * Retry/DLT defaults (ARCHITECTURE.md "Retries and DLT", SPEC-000 D-02): 3 attempts in total (1 + 2 retries),
 * backoff 1 s then 2 s, retry topics {@code <topic>-retry-0}, {@code <topic>-retry-1}, DLT {@code <topic>-dlt}.
 * Applied by {@link HomebankingRetryableTopic}.
 */
public final class RetryDefaults {

    public static final String ATTEMPTS = "3";
    public static final long INITIAL_DELAY_MS = 1000;
    public static final double MULTIPLIER = 2.0;
    public static final String RETRY_TOPIC_SUFFIX = "-retry";
    public static final String DLT_TOPIC_SUFFIX = "-dlt";
    public static final String PARTITIONS = "3";
    public static final String REPLICATION_FACTOR = "1";

    private RetryDefaults() {
    }
}
