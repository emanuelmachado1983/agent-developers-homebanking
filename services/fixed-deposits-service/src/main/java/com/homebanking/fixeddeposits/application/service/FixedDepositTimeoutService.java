package com.homebanking.fixeddeposits.application.service;

import com.homebanking.fixeddeposits.application.port.in.FixedDepositTimeoutUseCase;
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
 * Saga timeouts (SPEC-008 rules, steps PENDING and MATURING). A timeout never decides an outcome: it re-sends the same
 * command (same operationId; accounts-service is idempotent by it) and, when the attempts run out, gives up with
 * REQUIRES_ATTENTION. Each due deposit is handled in its own transaction, under the same pessimistic write lock as the
 * replies and re-checked under it (a reply that arrived meanwhile wins).
 */
@Service
public class FixedDepositTimeoutService implements FixedDepositTimeoutUseCase {

    private static final Logger log = LoggerFactory.getLogger(FixedDepositTimeoutService.class);

    private final FixedDepositPort depositPort;
    private final FixedDepositMessagePublisher publisher;
    private final Clock clock;
    private final TimeoutPolicy policy;
    private final int batchSize;
    private final TransactionTemplate transactionTemplate;

    public FixedDepositTimeoutService(FixedDepositPort depositPort, FixedDepositMessagePublisher publisher,
                                      Clock clock, TimeoutPolicy policy, SagaTimeoutSettings settings,
                                      PlatformTransactionManager transactionManager) {
        this.depositPort = depositPort;
        this.publisher = publisher;
        this.clock = clock;
        this.policy = policy;
        this.batchSize = settings.timeoutBatchSize();
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public int resendDueCommands() {
        List<UUID> due = depositPort.findTimedOutIds(clock.instant(), batchSize);
        int changed = 0;
        for (UUID id : due) {
            try {
                if (Boolean.TRUE.equals(transactionTemplate.execute(status -> handle(id)))) {
                    changed++;
                }
            } catch (RuntimeException e) {
                log.error("Saga timeout failed for fixedDepositId={}, the others continue", id, e);
            }
        }
        return changed;
    }

    private boolean handle(UUID id) {
        Optional<FixedDeposit> found = depositPort.findByIdForUpdate(id);
        if (found.isEmpty()) {
            return false;
        }
        FixedDeposit deposit = found.get();
        try (JobCorrelation ignored = new JobCorrelation(deposit)) {
            var status = deposit.status();
            Optional<FixedDepositAction> action = deposit.onTimeout(clock.instant(), policy);
            if (action.isEmpty()) {
                return false; // re-check under the lock: a reply got there first
            }
            depositPort.save(deposit);
            String correlationId = deposit.correlationId();
            switch (action.get()) {
                case FixedDepositAction.GaveUp gaveUp -> DepositAlerts.afterCommit(() -> log.error(
                        "Fixed deposit REQUIRES_ATTENTION: saga gave up after timeouts, state unknown: "
                                + "fixedDepositId={} state={} attentionReason={} correlationId={}",
                        gaveUp.depositId(), gaveUp.waitingIn(), gaveUp.reason(), correlationId));
                case FixedDepositAction resend -> {
                    publisher.publish(resend);
                    log.warn("Saga step timed out, command re-sent: fixedDepositId={} state={} attempt={} "
                            + "correlationId={}", deposit.id(), status, deposit.stepAttempts(), correlationId);
                }
            }
            return true;
        }
    }
}
