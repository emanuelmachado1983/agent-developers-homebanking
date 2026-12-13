package com.homebanking.fixeddeposits.application.service;

/** Settings of the scheduled scans that are not part of the domain policy. */
public record SagaTimeoutSettings(int timeoutBatchSize, int maturityBatchSize) {

    public SagaTimeoutSettings {
        if (timeoutBatchSize < 1) {
            throw new IllegalArgumentException("timeout batch size must be at least 1");
        }
        if (maturityBatchSize < 1) {
            throw new IllegalArgumentException("maturity batch size must be at least 1");
        }
    }
}
