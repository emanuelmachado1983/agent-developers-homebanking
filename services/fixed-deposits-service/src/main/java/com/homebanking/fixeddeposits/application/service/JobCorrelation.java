package com.homebanking.fixeddeposits.application.service;

import com.homebanking.fixeddeposits.domain.FixedDeposit;
import com.homebanking.messaging.correlation.CorrelationContext;
import org.slf4j.MDC;

/**
 * For the scheduled jobs: while a deposit is handled, the MDC carries the correlationId of the request that created it
 * and causationId = the deposit id, so the commands written to the outbox keep the flow's correlation. Restores the
 * previous values on close.
 */
final class JobCorrelation implements AutoCloseable {

    private final String previousCorrelation = MDC.get(CorrelationContext.CORRELATION_ID);
    private final String previousCausation = MDC.get(CorrelationContext.CAUSATION_ID);

    JobCorrelation(FixedDeposit deposit) {
        if (deposit.correlationId() != null) {
            MDC.put(CorrelationContext.CORRELATION_ID, deposit.correlationId());
        } else {
            MDC.remove(CorrelationContext.CORRELATION_ID);
        }
        MDC.put(CorrelationContext.CAUSATION_ID, deposit.id().toString());
    }

    @Override
    public void close() {
        restore(CorrelationContext.CORRELATION_ID, previousCorrelation);
        restore(CorrelationContext.CAUSATION_ID, previousCausation);
    }

    private static void restore(String key, String value) {
        if (value == null) {
            MDC.remove(key);
        } else {
            MDC.put(key, value);
        }
    }
}
