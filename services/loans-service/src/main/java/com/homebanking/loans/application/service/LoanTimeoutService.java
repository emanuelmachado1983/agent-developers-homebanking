package com.homebanking.loans.application.service;

import com.homebanking.loans.application.port.in.LoanTimeoutUseCase;
import com.homebanking.loans.application.port.out.LoanMessagePublisher;
import com.homebanking.loans.application.port.out.LoanPort;
import com.homebanking.loans.domain.Loan;
import com.homebanking.loans.domain.LoanAction;
import com.homebanking.loans.domain.LoanStatus;
import com.homebanking.loans.domain.TimeoutPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Saga timeouts (SPEC-008 rules, for the disbursement and for a {@code COLLECTING} installment). A timeout never
 * decides an outcome: it re-sends the same command (same operationId; accounts-service is idempotent by it) and, when
 * the attempts run out, gives up with REQUIRES_ATTENTION. Each due loan is handled in its own transaction, under the
 * same pessimistic write lock as the replies and re-checked under it (a reply that arrived meanwhile wins).
 */
@Service
public class LoanTimeoutService implements LoanTimeoutUseCase {

    private static final Logger log = LoggerFactory.getLogger(LoanTimeoutService.class);

    private final LoanPort loanPort;
    private final LoanMessagePublisher publisher;
    private final Clock clock;
    private final TimeoutPolicy policy;
    private final int batchSize;
    private final TransactionTemplate transactionTemplate;

    public LoanTimeoutService(LoanPort loanPort, LoanMessagePublisher publisher, Clock clock, TimeoutPolicy policy,
                              SagaTimeoutSettings settings, PlatformTransactionManager transactionManager) {
        this.loanPort = loanPort;
        this.publisher = publisher;
        this.clock = clock;
        this.policy = policy;
        this.batchSize = settings.timeoutBatchSize();
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public int resendDueCommands() {
        List<UUID> due = loanPort.findTimedOutIds(clock.instant(), batchSize);
        int changed = 0;
        for (UUID id : due) {
            try {
                if (Boolean.TRUE.equals(transactionTemplate.execute(status -> handle(id)))) {
                    changed++;
                }
            } catch (RuntimeException e) {
                log.error("Saga timeout failed for loanId={}, the others continue", id, e);
            }
        }
        return changed;
    }

    private boolean handle(UUID id) {
        Optional<Loan> found = loanPort.findByIdForUpdate(id);
        if (found.isEmpty()) {
            return false;
        }
        Loan loan = found.get();
        try (JobCorrelation ignored = new JobCorrelation(loan)) {
            LoanStatus status = loan.status();
            Optional<LoanAction> action = loan.onTimeout(clock.instant(), policy);
            if (action.isEmpty()) {
                return false; // re-check under the lock: a reply got there first
            }
            loanPort.save(loan);
            String correlationId = loan.correlationId();
            switch (action.get()) {
                case LoanAction.GaveUp gaveUp -> LoanAlerts.afterCommit(() -> log.error(
                        "Loan REQUIRES_ATTENTION: saga gave up after timeouts, state unknown: loanId={} state={} "
                                + "installment={} attentionReason={} correlationId={}",
                        gaveUp.loanId(), gaveUp.waitingIn(), gaveUp.installmentNumber(), gaveUp.reason(),
                        correlationId));
                case LoanAction resend -> {
                    publisher.publish(resend);
                    log.warn("Saga step timed out, command re-sent: loanId={} state={} attempt={} correlationId={}",
                            loan.id(), status, loan.stepAttempts(), correlationId);
                }
            }
            return true;
        }
    }
}
