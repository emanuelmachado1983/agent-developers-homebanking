package com.homebanking.transfers.application.service;

/** Settings of the timeout job that are not part of the domain policy. */
public record SagaTimeoutSettings(int batchSize) {

    public SagaTimeoutSettings {
        if (batchSize < 1) {
            throw new IllegalArgumentException("batchSize must be at least 1");
        }
    }
}
