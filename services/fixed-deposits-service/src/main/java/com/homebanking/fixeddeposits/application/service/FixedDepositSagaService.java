package com.homebanking.fixeddeposits.application.service;

import com.homebanking.fixeddeposits.application.port.in.FixedDepositReply;
import com.homebanking.fixeddeposits.application.port.in.FixedDepositReplyUseCase;
import com.homebanking.fixeddeposits.application.port.in.UnknownFixedDepositException;
import com.homebanking.fixeddeposits.application.port.out.FixedDepositMessagePublisher;
import com.homebanking.fixeddeposits.application.port.out.FixedDepositPort;
import com.homebanking.fixeddeposits.application.port.out.ProcessedMessagePort;
import com.homebanking.fixeddeposits.domain.AttentionReason;
import com.homebanking.fixeddeposits.domain.FixedDeposit;
import com.homebanking.fixeddeposits.domain.FixedDepositAction;
import com.homebanking.fixeddeposits.domain.FixedDepositStatus;
import com.homebanking.fixeddeposits.domain.InvalidTransitionException;
import com.homebanking.messaging.correlation.CorrelationContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import com.homebanking.fixeddeposits.domain.DayLength;
import java.time.Instant;
import java.util.function.BiFunction;

/**
 * Reacts to the replies of accounts-service, one transaction per reply: messageId already processed → nothing; the
 * deposit is loaded under a write lock (unknown sagaId = invalid message); the domain applies the transition (a reply
 * that does not fit is ignored and logged); the new state and the command it triggers are saved together (outbox).
 */
@Service
public class FixedDepositSagaService implements FixedDepositReplyUseCase {

    private static final Logger log = LoggerFactory.getLogger(FixedDepositSagaService.class);

    private final ProcessedMessagePort processedMessagePort;
    private final FixedDepositPort depositPort;
    private final FixedDepositMessagePublisher publisher;
    private final Clock clock;
    private final DayLength dayLength;

    public FixedDepositSagaService(ProcessedMessagePort processedMessagePort, FixedDepositPort depositPort,
                                   FixedDepositMessagePublisher publisher, Clock clock, DayLength dayLength) {
        this.processedMessagePort = processedMessagePort;
        this.depositPort = depositPort;
        this.publisher = publisher;
        this.clock = clock;
        this.dayLength = dayLength;
    }

    @Override
    @Transactional
    public void onDebited(FixedDepositReply reply) {
        handle("AccountDebited", reply, (deposit, now) -> {
            deposit.onDebited(reply.operationId(), now, dayLength);
            return null;
        });
    }

    @Override
    @Transactional
    public void onDebitRejected(FixedDepositReply reply) {
        handle("AccountDebitRejected", reply, (deposit, now) -> {
            deposit.onDebitRejected(reply.operationId(), reply.reason(), now);
            return null;
        });
    }

    @Override
    @Transactional
    public void onCredited(FixedDepositReply reply) {
        handle("AccountCredited", reply, (deposit, now) -> {
            deposit.onCredited(reply.operationId(), now);
            return null;
        });
    }

    @Override
    @Transactional
    public void onCreditRejected(FixedDepositReply reply) {
        handle("AccountCreditRejected", reply,
                (deposit, now) -> deposit.onCreditRejected(reply.operationId(), reply.reason(), now));
    }

    private void handle(String replyType, FixedDepositReply reply,
                        BiFunction<FixedDeposit, Instant, FixedDepositAction> transition) {
        if (!processedMessagePort.markProcessed(reply.messageId())) {
            log.info("{} already processed (same messageId), skipped: fixedDepositId={}", replyType, reply.sagaId());
            return;
        }
        FixedDeposit deposit = depositPort.findByIdForUpdate(reply.sagaId())
                .orElseThrow(UnknownFixedDepositException::new);
        FixedDepositAction action;
        try {
            action = transition.apply(deposit, clock.instant());
        } catch (InvalidTransitionException e) {
            if (deposit.status() == FixedDepositStatus.REQUIRES_ATTENTION
                    && deposit.attentionReason() != AttentionReason.PAYOUT_REJECTED) {
                // D-008-02: the saga gave up by timeout; this reply tells what accounts-service really did.
                log.error("{} arrived after the fixed deposit gave up by timeout, NOT applied (manual fix needed): "
                                + "fixedDepositId={} operationId={} attentionReason={} correlationId={}",
                        replyType, deposit.id(), reply.operationId(), deposit.attentionReason(),
                        MDC.get(CorrelationContext.CORRELATION_ID));
                return;
            }
            log.info("{} ignored (duplicate, late or out of order): fixedDepositId={} status={} operationId={}",
                    replyType, deposit.id(), deposit.status(), reply.operationId());
            return;
        }
        depositPort.save(deposit);
        if (action instanceof FixedDepositAction.RequireAttention attention) {
            String correlationId = MDC.get(CorrelationContext.CORRELATION_ID);
            DepositAlerts.afterCommit(() -> log.error("Fixed deposit REQUIRES_ATTENTION: payout rejected, money "
                            + "debited and not paid back: fixedDepositId={} state={} attentionReason={} "
                            + "correlationId={} rejection={}", attention.depositId(), FixedDepositStatus.MATURING,
                    AttentionReason.PAYOUT_REJECTED, correlationId, attention.rejectionReason()));
        }
        if (action != null) {
            publisher.publish(action);
        }
        log.info("{} applied: fixedDepositId={} status={}", replyType, deposit.id(), deposit.status());
    }
}
