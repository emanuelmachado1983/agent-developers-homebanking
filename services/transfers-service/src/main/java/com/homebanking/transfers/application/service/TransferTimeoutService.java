package com.homebanking.transfers.application.service;

import com.homebanking.messaging.correlation.CorrelationContext;
import com.homebanking.transfers.application.port.in.TransferTimeoutUseCase;
import com.homebanking.transfers.application.port.out.TransferMessagePublisher;
import com.homebanking.transfers.application.port.out.TransferPort;
import com.homebanking.transfers.domain.Transfer;
import com.homebanking.transfers.domain.TransferAction;
import com.homebanking.transfers.domain.TimeoutPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Saga timeouts (SPEC-008). A timeout never decides an outcome: it re-sends the same command (same operationId;
 * accounts-service is idempotent by it) and, when the attempts run out, gives up with REQUIRES_ATTENTION.
 * <p>
 * Each due transfer is handled in its own transaction, loaded under the same pessimistic write lock as the replies and
 * re-checked under it (a reply that arrived meanwhile wins). The re-sent command goes through the outbox with the
 * transfer's correlationId, causationId = transfer id and a new messageId.
 */
@Service
public class TransferTimeoutService implements TransferTimeoutUseCase {

    private static final Logger log = LoggerFactory.getLogger(TransferTimeoutService.class);

    private final TransferPort transferPort;
    private final TransferMessagePublisher publisher;
    private final Clock clock;
    private final TimeoutPolicy policy;
    private final int batchSize;
    private final TransactionTemplate transactionTemplate;

    public TransferTimeoutService(TransferPort transferPort, TransferMessagePublisher publisher, Clock clock,
                                  TimeoutPolicy policy, SagaTimeoutSettings settings,
                                  PlatformTransactionManager transactionManager) {
        this.transferPort = transferPort;
        this.publisher = publisher;
        this.clock = clock;
        this.policy = policy;
        this.batchSize = settings.batchSize();
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public int resendDueCommands() {
        List<UUID> due = transferPort.findDueIds(clock.instant(), batchSize);
        int changed = 0;
        for (UUID id : due) {
            try {
                if (Boolean.TRUE.equals(transactionTemplate.execute(status -> handle(id)))) {
                    changed++;
                }
            } catch (RuntimeException e) {
                log.error("Saga timeout failed for transferId={}, the others continue", id, e);
            }
        }
        return changed;
    }

    private boolean handle(UUID id) {
        Optional<Transfer> found = transferPort.findByIdForUpdate(id);
        if (found.isEmpty()) {
            return false;
        }
        Transfer transfer = found.get();
        Instant now = clock.instant();
        String previousCorrelation = MDC.get(CorrelationContext.CORRELATION_ID);
        String previousCausation = MDC.get(CorrelationContext.CAUSATION_ID);
        String correlationId = transfer.correlationId();
        try {
            if (correlationId != null) {
                MDC.put(CorrelationContext.CORRELATION_ID, correlationId);
            } else {
                MDC.remove(CorrelationContext.CORRELATION_ID);
            }
            MDC.put(CorrelationContext.CAUSATION_ID, transfer.id().toString());
            var status = transfer.status();
            Optional<TransferAction> action = transfer.onTimeout(now, policy);
            if (action.isEmpty()) {
                return false; // re-check under the lock: a reply got there first
            }
            transferPort.save(transfer);
            switch (action.get()) {
                case TransferAction.GaveUp gaveUp -> logGaveUpAfterCommit(gaveUp, correlationId);
                case TransferAction resend -> {
                    publisher.publish(resend);
                    log.warn("Saga step timed out, command re-sent: transferId={} state={} attempt={} "
                                    + "correlationId={}", transfer.id(), status, transfer.stepAttempts(),
                            correlationId);
                }
            }
            return true;
        } finally {
            restore(CorrelationContext.CORRELATION_ID, previousCorrelation);
            restore(CorrelationContext.CAUSATION_ID, previousCausation);
        }
    }

    private static void restore(String key, String value) {
        if (value == null) {
            MDC.remove(key);
        } else {
            MDC.put(key, value);
        }
    }

    /** Logged only once REQUIRES_ATTENTION is durable (a rolled-back transaction must not alert). */
    private static void logGaveUpAfterCommit(TransferAction.GaveUp gaveUp, String correlationId) {
        Runnable alert = () -> log.error("Transfer REQUIRES_ATTENTION: saga gave up after timeouts, state unknown: "
                        + "transferId={} state={} attentionReason={} correlationId={}",
                gaveUp.transferId(), gaveUp.waitingIn(), gaveUp.reason(), correlationId);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    alert.run();
                }
            });
        } else {
            alert.run();
        }
    }
}
