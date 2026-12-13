package com.homebanking.transfers.adapter.in.scheduling;

import com.homebanking.transfers.application.port.in.TransferTimeoutUseCase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * SPEC-008: every {@code transfers.saga.timeout.scan-interval} (default 5 s) looks for saga steps that did not get a
 * reply in time. Disable with {@code transfers.saga.timeout.scheduling-enabled=false}; tests then call
 * {@link #runOnce()} (or the use case) themselves, with a controlled Clock.
 */
@Component
@ConditionalOnProperty(name = "transfers.saga.timeout.scheduling-enabled", havingValue = "true", matchIfMissing = true)
public class TransferTimeoutJob {

    private static final Logger log = LoggerFactory.getLogger(TransferTimeoutJob.class);

    private final TransferTimeoutUseCase useCase;

    TransferTimeoutJob(TransferTimeoutUseCase useCase) {
        this.useCase = useCase;
    }

    @Scheduled(fixedDelayString = "${transfers.saga.timeout.scan-interval:5s}",
            initialDelayString = "${transfers.saga.timeout.scan-interval:5s}")
    public void runOnce() {
        try {
            useCase.resendDueCommands();
        } catch (RuntimeException e) {
            log.error("Saga timeout scan failed, will retry on the next run", e);
        }
    }
}
