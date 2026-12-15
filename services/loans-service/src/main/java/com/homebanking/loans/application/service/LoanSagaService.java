package com.homebanking.loans.application.service;

import com.homebanking.loans.application.port.in.LoanReply;
import com.homebanking.loans.application.port.in.LoanReplyUseCase;
import com.homebanking.loans.application.port.in.UnknownLoanException;
import com.homebanking.loans.application.port.out.LoanMessagePublisher;
import com.homebanking.loans.application.port.out.LoanPort;
import com.homebanking.loans.application.port.out.ProcessedMessagePort;
import com.homebanking.loans.domain.AttentionReason;
import com.homebanking.loans.domain.DayLength;
import com.homebanking.loans.domain.InvalidTransitionException;
import com.homebanking.loans.domain.Loan;
import com.homebanking.loans.domain.LoanAction;
import com.homebanking.loans.domain.LoanStatus;
import com.homebanking.messaging.correlation.CorrelationContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.function.BiFunction;

/**
 * Reacts to the replies of accounts-service, one transaction per reply: messageId already processed → nothing; the
 * loan is loaded under a write lock (unknown sagaId = invalid message); the domain applies the transition (a reply
 * that does not fit, including one of an earlier attempt, is ignored and logged); the new state and the command it
 * triggers are saved together (outbox).
 */
@Service
public class LoanSagaService implements LoanReplyUseCase {

    private static final Logger log = LoggerFactory.getLogger(LoanSagaService.class);

    private final ProcessedMessagePort processedMessagePort;
    private final LoanPort loanPort;
    private final LoanMessagePublisher publisher;
    private final Clock clock;
    private final DayLength dayLength;

    public LoanSagaService(ProcessedMessagePort processedMessagePort, LoanPort loanPort,
                           LoanMessagePublisher publisher, Clock clock, DayLength dayLength) {
        this.processedMessagePort = processedMessagePort;
        this.loanPort = loanPort;
        this.publisher = publisher;
        this.clock = clock;
        this.dayLength = dayLength;
    }

    @Override
    @Transactional
    public void onCredited(LoanReply reply) {
        handle("AccountCredited", reply, (loan, now) -> {
            loan.onCredited(reply.operationId(), now, dayLength);
            return Optional.empty();
        });
    }

    @Override
    @Transactional
    public void onCreditRejected(LoanReply reply) {
        handle("AccountCreditRejected", reply, (loan, now) -> {
            loan.onCreditRejected(reply.operationId(), reply.reason(), now);
            return Optional.empty();
        });
    }

    @Override
    @Transactional
    public void onDebited(LoanReply reply) {
        handle("AccountDebited", reply, (loan, now) -> {
            loan.onDebited(reply.operationId(), now);
            return Optional.empty();
        });
    }

    @Override
    @Transactional
    public void onDebitRejected(LoanReply reply) {
        handle("AccountDebitRejected", reply,
                (loan, now) -> loan.onDebitRejected(reply.operationId(), reply.reason(), now, dayLength));
    }

    private void handle(String replyType, LoanReply reply,
                        BiFunction<Loan, Instant, Optional<LoanAction>> transition) {
        if (!processedMessagePort.markProcessed(reply.messageId())) {
            log.info("{} already processed (same messageId), skipped: loanId={}", replyType, reply.sagaId());
            return;
        }
        Loan loan = loanPort.findByIdForUpdate(reply.sagaId()).orElseThrow(UnknownLoanException::new);
        Optional<LoanAction> action;
        try {
            action = transition.apply(loan, clock.instant());
        } catch (InvalidTransitionException e) {
            if (loan.status() == LoanStatus.REQUIRES_ATTENTION
                    && loan.attentionReason() != AttentionReason.INSTALLMENT_REJECTED) {
                // D-008-02: the saga gave up by timeout; this reply tells what accounts-service really did.
                log.error("{} arrived after the loan gave up by timeout, NOT applied (manual fix needed): "
                                + "loanId={} operationId={} attentionReason={} correlationId={}",
                        replyType, loan.id(), reply.operationId(), loan.attentionReason(),
                        MDC.get(CorrelationContext.CORRELATION_ID));
                return;
            }
            log.info("{} ignored (duplicate, late or out of order): loanId={} status={} operationId={}",
                    replyType, loan.id(), loan.status(), reply.operationId());
            return;
        }
        loanPort.save(loan);
        action.ifPresent(a -> {
            if (a instanceof LoanAction.RequireAttention attention) {
                String correlationId = MDC.get(CorrelationContext.CORRELATION_ID);
                LoanAlerts.afterCommit(() -> log.error("Loan REQUIRES_ATTENTION: installment rejected: loanId={} "
                                + "state={} installment={} attentionReason={} correlationId={} rejection={}",
                        attention.loanId(), LoanStatus.ACTIVE, attention.installmentNumber(),
                        AttentionReason.INSTALLMENT_REJECTED, correlationId, attention.rejectionReason()));
            }
            publisher.publish(a);
        });
        log.info("{} applied: loanId={} status={}", replyType, loan.id(), loan.status());
    }
}
