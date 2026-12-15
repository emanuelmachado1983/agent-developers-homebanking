package com.homebanking.loans.application.service;

import com.homebanking.loans.domain.Loan;
import com.homebanking.messaging.correlation.CorrelationContext;
import org.slf4j.MDC;

/**
 * For the scheduled jobs: while a loan is handled, the MDC carries the correlationId of the request that created it
 * and causationId = the loan id, so the commands written to the outbox keep the flow's correlation. Restores the
 * previous values on close.
 */
final class JobCorrelation implements AutoCloseable {

    private final String previousCorrelation = MDC.get(CorrelationContext.CORRELATION_ID);
    private final String previousCausation = MDC.get(CorrelationContext.CAUSATION_ID);

    JobCorrelation(Loan loan) {
        if (loan.correlationId() != null) {
            MDC.put(CorrelationContext.CORRELATION_ID, loan.correlationId());
        } else {
            MDC.remove(CorrelationContext.CORRELATION_ID);
        }
        MDC.put(CorrelationContext.CAUSATION_ID, loan.id().toString());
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
