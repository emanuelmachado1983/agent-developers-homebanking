package com.homebanking.transfers.application.service;

import com.homebanking.messaging.correlation.CorrelationContext;
import com.homebanking.transfers.application.port.in.TransferReply;
import com.homebanking.transfers.application.port.in.TransferReplyUseCase;
import com.homebanking.transfers.application.port.in.UnknownTransferException;
import com.homebanking.transfers.application.port.out.ProcessedMessagePort;
import com.homebanking.transfers.application.port.out.TransferMessagePublisher;
import com.homebanking.transfers.application.port.out.TransferPort;
import com.homebanking.transfers.domain.AttentionReason;
import com.homebanking.transfers.domain.InvalidTransitionException;
import com.homebanking.transfers.domain.Transfer;
import com.homebanking.transfers.domain.TransferAction;
import com.homebanking.transfers.domain.TimeoutPolicy;
import com.homebanking.transfers.domain.TransferStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.util.function.BiFunction;

/**
 * Reacts to the replies of accounts-service, one transaction per reply:
 * <ol>
 *     <li>messageId already processed → nothing;</li>
 *     <li>the transfer is loaded under a write lock; an unknown sagaId is an invalid message (D-004-03);</li>
 *     <li>the domain applies the transition; a reply that does not fit (duplicate, late, out of order) is ignored and
 *     logged at INFO (D-004-05);</li>
 *     <li>the new state and the command/event it triggers are saved together (outbox).</li>
 * </ol>
 */
@Service
public class TransferSagaService implements TransferReplyUseCase {

    private static final Logger log = LoggerFactory.getLogger(TransferSagaService.class);

    private final ProcessedMessagePort processedMessagePort;
    private final TransferPort transferPort;
    private final TransferMessagePublisher publisher;
    private final Clock clock;
    private final TimeoutPolicy timeoutPolicy;

    public TransferSagaService(ProcessedMessagePort processedMessagePort, TransferPort transferPort,
                               TransferMessagePublisher publisher, Clock clock,
                               TimeoutPolicy timeoutPolicy) {
        this.processedMessagePort = processedMessagePort;
        this.transferPort = transferPort;
        this.publisher = publisher;
        this.clock = clock;
        this.timeoutPolicy = timeoutPolicy;
    }

    @Override
    @Transactional
    public void onDebited(TransferReply reply) {
        handle("AccountDebited", reply, (transfer, now) -> transfer.onDebited(reply.operationId(), now, timeoutPolicy));
    }

    @Override
    @Transactional
    public void onDebitRejected(TransferReply reply) {
        handle("AccountDebitRejected", reply,
                (transfer, now) -> transfer.onDebitRejected(reply.operationId(), reply.reason(), now, timeoutPolicy));
    }

    @Override
    @Transactional
    public void onCredited(TransferReply reply) {
        handle("AccountCredited", reply, (transfer, now) -> transfer.onCredited(reply.operationId(), now, timeoutPolicy));
    }

    @Override
    @Transactional
    public void onCreditRejected(TransferReply reply) {
        handle("AccountCreditRejected", reply,
                (transfer, now) -> transfer.onCreditRejected(reply.operationId(), reply.reason(), now, timeoutPolicy));
    }

    /** Logged only once the REQUIRES_ATTENTION state is durable (a rolled-back transaction must not alert). */
    private static void logRequiresAttentionAfterCommit(TransferAction.RequireAttention attention) {
        String correlationId = MDC.get(CorrelationContext.CORRELATION_ID);
        Runnable alert = () -> log.error("Transfer REQUIRES_ATTENTION: reversal rejected, money debited and not "
                        + "returned: transferId={} correlationId={} reversalReason={}",
                attention.transferId(), correlationId, attention.reversalReason());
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

    private void handle(String replyType, TransferReply reply, BiFunction<Transfer, Instant, TransferAction> transition) {
        if (!processedMessagePort.markProcessed(reply.messageId())) {
            log.info("{} already processed (same messageId), skipped: transferId={}", replyType, reply.sagaId());
            return;
        }
        Transfer transfer = transferPort.findByIdForUpdate(reply.sagaId()).orElseThrow(UnknownTransferException::new);
        TransferAction action;
        try {
            action = transition.apply(transfer, clock.instant());
        } catch (InvalidTransitionException e) {
            if (transfer.status() == TransferStatus.REQUIRES_ATTENTION && transfer.attentionReason() != null
                    && transfer.attentionReason() != AttentionReason.REVERSAL_REJECTED) {
                // D-008-02: the saga gave up by timeout; this reply tells what accounts-service really did.
                log.error("{} arrived after the transfer gave up by timeout, NOT applied (manual fix needed): "
                                + "transferId={} operationId={} attentionReason={} correlationId={}",
                        replyType, transfer.id(), reply.operationId(), transfer.attentionReason(),
                        MDC.get(CorrelationContext.CORRELATION_ID));
                return;
            }
            log.info("{} ignored (duplicate, late or out of order): transferId={} status={} operationId={}",
                    replyType, transfer.id(), transfer.status(), reply.operationId());
            return;
        }
        transferPort.save(transfer);
        if (action instanceof TransferAction.RequireAttention attention) {
            logRequiresAttentionAfterCommit(attention);
        }
        publisher.publish(action);
        log.info("{} applied: transferId={} status={}", replyType, transfer.id(), transfer.status());
    }
}
