package com.homebanking.loans.application.service;

/** Settings of the scheduled scans that are not part of the domain policy. */
public record SagaTimeoutSettings(int timeoutBatchSize, int collectionBatchSize) {

    public SagaTimeoutSettings {
        if (timeoutBatchSize < 1) {
            throw new IllegalArgumentException("timeout batch size must be at least 1");
        }
        if (collectionBatchSize < 1) {
            throw new IllegalArgumentException("collection batch size must be at least 1");
        }
    }
}
