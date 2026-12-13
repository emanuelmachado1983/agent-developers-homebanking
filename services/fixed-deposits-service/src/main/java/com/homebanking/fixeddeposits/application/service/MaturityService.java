package com.homebanking.fixeddeposits.application.service;

import com.homebanking.fixeddeposits.application.port.in.MaturityUseCase;
import com.homebanking.fixeddeposits.application.port.out.FixedDepositMessagePublisher;
import com.homebanking.fixeddeposits.application.port.out.FixedDepositPort;
import com.homebanking.fixeddeposits.domain.FixedDeposit;
import com.homebanking.fixeddeposits.domain.FixedDepositAction;
import com.homebanking.fixeddeposits.domain.TimeoutPolicy;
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
 * Maturity job (SPEC-010): each matured {@code ACTIVE} deposit, in its own transaction: lock, re-check under the lock,
 * {@code ACTIVE → MATURING}, payout command in the outbox. The command keeps the correlationId of the POST that
 * created the deposit; causationId = the deposit id. Deposits that matured while the service was paused are paid on
 * the next run.
 */
@Service
public class MaturityService implements MaturityUseCase {

    private static final Logger log = LoggerFactory.getLogger(MaturityService.class);

    private final FixedDepositPort depositPort;
    private final FixedDepositMessagePublisher publisher;
    private final Clock clock;
    private final TimeoutPolicy policy;
    private final int batchSize;
    private final TransactionTemplate transactionTemplate;

    public MaturityService(FixedDepositPort depositPort, FixedDepositMessagePublisher publisher, Clock clock,
                           TimeoutPolicy policy, SagaTimeoutSettings settings,
                           PlatformTransactionManager transactionManager) {
        this.depositPort = depositPort;
        this.publisher = publisher;
        this.clock = clock;
        this.policy = policy;
        this.batchSize = settings.maturityBatchSize();
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public int payMaturedDeposits() {
        List<UUID> matured = depositPort.findMaturedIds(clock.instant(), batchSize);
        int started = 0;
        for (UUID id : matured) {
            try {
                if (Boolean.TRUE.equals(transactionTemplate.execute(status -> handle(id)))) {
                    started++;
                }
            } catch (RuntimeException e) {
                log.error("Payout could not be started for fixedDepositId={}, the others continue", id, e);
            }
        }
        return started;
    }

    private boolean handle(UUID id) {
        Optional<FixedDeposit> found = depositPort.findByIdForUpdate(id);
        if (found.isEmpty()) {
            return false;
        }
        FixedDeposit deposit = found.get();
        try (JobCorrelation ignored = new JobCorrelation(deposit)) {
            Optional<FixedDepositAction> action = deposit.onMaturity(clock.instant(), policy);
            if (action.isEmpty()) {
                return false; // re-check under the lock: another run got there first
            }
            depositPort.save(deposit);
            publisher.publish(action.get());
            log.info("Fixed deposit matured, payout sent: fixedDepositId={}", deposit.id());
            return true;
        }
    }
}
