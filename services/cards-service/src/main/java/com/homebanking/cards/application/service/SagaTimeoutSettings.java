package com.homebanking.cards.application.service;

/** Settings of the scheduled scans that are not part of the domain policy. */
public record SagaTimeoutSettings(int timeoutBatchSize, int closingBatchSize) {

    public SagaTimeoutSettings {
        if (timeoutBatchSize < 1) {
            throw new IllegalArgumentException("timeout batch size must be at least 1");
        }
        if (closingBatchSize < 1) {
            throw new IllegalArgumentException("closing batch size must be at least 1");
        }
    }
}
