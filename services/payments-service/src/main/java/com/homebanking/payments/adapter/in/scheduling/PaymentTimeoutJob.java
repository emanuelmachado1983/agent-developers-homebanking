package com.homebanking.payments.adapter.in.scheduling;

import com.homebanking.payments.application.port.in.PaymentTimeoutUseCase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Every {@code payments.saga.timeout.scan-interval} (default 5 s) looks for payments that did not get a reply in time.
 * Disable with {@code payments.saga.timeout.scheduling-enabled=false}; tests then call {@link #runOnce()} (or the use
 * case) themselves, with a controlled Clock.
 */
@Component
@ConditionalOnProperty(name = "payments.saga.timeout.scheduling-enabled", havingValue = "true",
        matchIfMissing = true)
public class PaymentTimeoutJob {

    private static final Logger log = LoggerFactory.getLogger(PaymentTimeoutJob.class);

    private final PaymentTimeoutUseCase useCase;

    PaymentTimeoutJob(PaymentTimeoutUseCase useCase) {
        this.useCase = useCase;
    }

    @Scheduled(fixedDelayString = "${payments.saga.timeout.scan-interval:5s}",
            initialDelayString = "${payments.saga.timeout.scan-interval:5s}")
    public void runOnce() {
        try {
            useCase.resendDueCommands();
        } catch (RuntimeException e) {
            log.error("Saga timeout scan failed, will retry on the next run", e);
        }
    }
}
