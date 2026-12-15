package com.homebanking.loans.application.service;

import com.homebanking.loans.application.port.in.InstallmentCollectionUseCase;
import com.homebanking.loans.application.port.out.LoanMessagePublisher;
import com.homebanking.loans.application.port.out.LoanPort;
import com.homebanking.loans.domain.Loan;
import com.homebanking.loans.domain.LoanAction;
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
 * Collection job (SPEC-014): each loan whose oldest unpaid installment is due, in its own transaction: lock, re-check
 * under the lock, installment → {@code COLLECTING} with a new attempt, debit command in the outbox. The command keeps
 * the correlationId of the POST that created the loan; causationId = the loan id. The domain only ever attempts the
 * oldest unpaid installment, one at a time.
 */
@Service
public class LoanCollectionService implements InstallmentCollectionUseCase {

    private static final Logger log = LoggerFactory.getLogger(LoanCollectionService.class);

    private final LoanPort loanPort;
    private final LoanMessagePublisher publisher;
    private final Clock clock;
    private final TimeoutPolicy policy;
    private final int batchSize;
    private final TransactionTemplate transactionTemplate;

    public LoanCollectionService(LoanPort loanPort, LoanMessagePublisher publisher, Clock clock,
                                 TimeoutPolicy policy, SagaTimeoutSettings settings,
                                 PlatformTransactionManager transactionManager) {
        this.loanPort = loanPort;
        this.publisher = publisher;
        this.clock = clock;
        this.policy = policy;
        this.batchSize = settings.collectionBatchSize();
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public int collectDueInstallments() {
        List<UUID> due = loanPort.findDueForCollectionIds(clock.instant(), batchSize);
        int started = 0;
        for (UUID id : due) {
            try {
                if (Boolean.TRUE.equals(transactionTemplate.execute(status -> handle(id)))) {
                    started++;
                }
            } catch (RuntimeException e) {
                log.error("Collection could not be started for loanId={}, the others continue", id, e);
            }
        }
        return started;
    }

    private boolean handle(UUID id) {
        Optional<Loan> found = loanPort.findByIdForUpdate(id);
        if (found.isEmpty()) {
            return false;
        }
        Loan loan = found.get();
        try (JobCorrelation ignored = new JobCorrelation(loan)) {
            Optional<LoanAction> action = loan.onCollectionDue(clock.instant(), policy);
            if (action.isEmpty()) {
                return false; // re-check under the lock: another run or a reply got there first
            }
            loanPort.save(loan);
            publisher.publish(action.get());
            log.info("Installment collection started: loanId={}", loan.id());
            return true;
        }
    }
}
