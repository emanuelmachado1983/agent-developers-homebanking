package com.homebanking.cards.application.service;

import com.homebanking.cards.domain.CardPayment;
import com.homebanking.messaging.correlation.CorrelationContext;
import org.slf4j.MDC;

/**
 * For the scheduled jobs: while a payment is handled, the MDC carries the correlationId of the request that created it
 * and causationId = the payment id, so the commands written to the outbox keep the flow's correlation. Restores the
 * previous values on close.
 */
final class JobCorrelation implements AutoCloseable {

    private final String previousCorrelation = MDC.get(CorrelationContext.CORRELATION_ID);
    private final String previousCausation = MDC.get(CorrelationContext.CAUSATION_ID);

    JobCorrelation(CardPayment payment) {
        if (payment.correlationId() != null) {
            MDC.put(CorrelationContext.CORRELATION_ID, payment.correlationId());
        } else {
            MDC.remove(CorrelationContext.CORRELATION_ID);
        }
        MDC.put(CorrelationContext.CAUSATION_ID, payment.id().toString());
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
