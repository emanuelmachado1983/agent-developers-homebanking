package com.homebanking.fixeddeposits.adapter.in.scheduling;

import com.homebanking.fixeddeposits.application.port.in.FixedDepositTimeoutUseCase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Every {@code fixed-deposits.saga.timeout.scan-interval} (default 5 s) looks for steps (PENDING, MATURING) that did
 * not get a reply in time. Disable with {@code fixed-deposits.saga.timeout.scheduling-enabled=false}; tests then call
 * {@link #runOnce()} (or the use case) themselves, with a controlled Clock.
 */
@Component
@ConditionalOnProperty(name = "fixed-deposits.saga.timeout.scheduling-enabled", havingValue = "true",
        matchIfMissing = true)
public class FixedDepositTimeoutJob {

    private static final Logger log = LoggerFactory.getLogger(FixedDepositTimeoutJob.class);

    private final FixedDepositTimeoutUseCase useCase;

    FixedDepositTimeoutJob(FixedDepositTimeoutUseCase useCase) {
        this.useCase = useCase;
    }

    @Scheduled(fixedDelayString = "${fixed-deposits.saga.timeout.scan-interval:5s}",
            initialDelayString = "${fixed-deposits.saga.timeout.scan-interval:5s}")
    public void runOnce() {
        try {
            useCase.resendDueCommands();
        } catch (RuntimeException e) {
            log.error("Saga timeout scan failed, will retry on the next run", e);
        }
    }
}
