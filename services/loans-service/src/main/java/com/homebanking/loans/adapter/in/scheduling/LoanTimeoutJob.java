package com.homebanking.loans.adapter.in.scheduling;

import com.homebanking.loans.application.port.in.LoanTimeoutUseCase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Every {@code loans.saga.timeout.scan-interval} (default 5 s) looks for steps (disbursement, collecting installment)
 * that did not get a reply in time. Disable with {@code loans.saga.timeout.scheduling-enabled=false}; tests then call
 * {@link #runOnce()} (or the use case) themselves, with a controlled Clock.
 */
@Component
@ConditionalOnProperty(name = "loans.saga.timeout.scheduling-enabled", havingValue = "true", matchIfMissing = true)
public class LoanTimeoutJob {

    private static final Logger log = LoggerFactory.getLogger(LoanTimeoutJob.class);

    private final LoanTimeoutUseCase useCase;

    LoanTimeoutJob(LoanTimeoutUseCase useCase) {
        this.useCase = useCase;
    }

    @Scheduled(fixedDelayString = "${loans.saga.timeout.scan-interval:5s}",
            initialDelayString = "${loans.saga.timeout.scan-interval:5s}")
    public void runOnce() {
        try {
            useCase.resendDueCommands();
        } catch (RuntimeException e) {
            log.error("Saga timeout scan failed, will retry on the next run", e);
        }
    }
}
