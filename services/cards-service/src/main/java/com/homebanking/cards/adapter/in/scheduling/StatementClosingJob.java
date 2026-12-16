package com.homebanking.cards.adapter.in.scheduling;

import com.homebanking.cards.application.port.in.StatementClosingUseCase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Every {@code cards.closing.scan-interval} (default 5 s) closes the statements that are due (one per card per run).
 * Disable with {@code cards.closing.scheduling-enabled=false}; tests then call {@link #runOnce()} (or the use case)
 * themselves, with a controlled Clock.
 */
@Component
@ConditionalOnProperty(name = "cards.closing.scheduling-enabled", havingValue = "true", matchIfMissing = true)
public class StatementClosingJob {

    private static final Logger log = LoggerFactory.getLogger(StatementClosingJob.class);

    private final StatementClosingUseCase useCase;

    StatementClosingJob(StatementClosingUseCase useCase) {
        this.useCase = useCase;
    }

    @Scheduled(fixedDelayString = "${cards.closing.scan-interval:5s}",
            initialDelayString = "${cards.closing.scan-interval:5s}")
    public void runOnce() {
        try {
            useCase.closeDueStatements();
        } catch (RuntimeException e) {
            log.error("Statement closing scan failed, will retry on the next run", e);
        }
    }
}
