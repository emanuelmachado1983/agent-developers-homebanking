package com.homebanking.loans.adapter.in.scheduling;

import com.homebanking.loans.application.port.in.InstallmentCollectionUseCase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Every {@code loans.collection.scan-interval} (default 5 s) starts the collection of the installments that are due.
 * Disable with {@code loans.collection.scheduling-enabled=false}; tests then call {@link #runOnce()} (or the use case)
 * themselves, with a controlled Clock.
 */
@Component
@ConditionalOnProperty(name = "loans.collection.scheduling-enabled", havingValue = "true", matchIfMissing = true)
public class InstallmentCollectionJob {

    private static final Logger log = LoggerFactory.getLogger(InstallmentCollectionJob.class);

    private final InstallmentCollectionUseCase useCase;

    InstallmentCollectionJob(InstallmentCollectionUseCase useCase) {
        this.useCase = useCase;
    }

    @Scheduled(fixedDelayString = "${loans.collection.scan-interval:5s}",
            initialDelayString = "${loans.collection.scan-interval:5s}")
    public void runOnce() {
        try {
            useCase.collectDueInstallments();
        } catch (RuntimeException e) {
            log.error("Collection scan failed, will retry on the next run", e);
        }
    }
}
