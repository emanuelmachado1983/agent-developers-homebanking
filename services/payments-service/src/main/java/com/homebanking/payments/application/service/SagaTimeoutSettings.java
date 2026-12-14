package com.homebanking.payments.application.service;

/** Settings of the scheduled scan that are not part of the domain policy. */
public record SagaTimeoutSettings(int timeoutBatchSize) {

    public SagaTimeoutSettings {
        if (timeoutBatchSize < 1) {
            throw new IllegalArgumentException("timeout batch size must be at least 1");
        }
    }
}
