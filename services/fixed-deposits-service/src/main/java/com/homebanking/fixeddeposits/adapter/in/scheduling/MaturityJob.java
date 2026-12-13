package com.homebanking.fixeddeposits.adapter.in.scheduling;

import com.homebanking.fixeddeposits.application.port.in.MaturityUseCase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Every {@code fixed-deposits.maturity.scan-interval} (default 5 s) pays the deposits whose {@code maturesAt} passed.
 * Disable with {@code fixed-deposits.maturity.scheduling-enabled=false}; tests then call {@link #runOnce()} (or the
 * use case) themselves, with a controlled Clock.
 */
@Component
@ConditionalOnProperty(name = "fixed-deposits.maturity.scheduling-enabled", havingValue = "true",
        matchIfMissing = true)
public class MaturityJob {

    private static final Logger log = LoggerFactory.getLogger(MaturityJob.class);

    private final MaturityUseCase useCase;

    MaturityJob(MaturityUseCase useCase) {
        this.useCase = useCase;
    }

    @Scheduled(fixedDelayString = "${fixed-deposits.maturity.scan-interval:5s}",
            initialDelayString = "${fixed-deposits.maturity.scan-interval:5s}")
    public void runOnce() {
        try {
            useCase.payMaturedDeposits();
        } catch (RuntimeException e) {
            log.error("Maturity scan failed, will retry on the next run", e);
        }
    }
}
