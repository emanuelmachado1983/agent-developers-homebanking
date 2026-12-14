package com.homebanking.payments.application.service;

import com.homebanking.messaging.correlation.CorrelationContext;
import com.homebanking.payments.application.port.in.PaymentReply;
import com.homebanking.payments.application.port.in.PaymentReplyUseCase;
import com.homebanking.payments.application.port.in.UnknownPaymentException;
import com.homebanking.payments.application.port.out.PaymentPort;
import com.homebanking.payments.application.port.out.ProcessedMessagePort;
import com.homebanking.payments.domain.InvalidTransitionException;
import com.homebanking.payments.domain.Payment;
import com.homebanking.payments.domain.PaymentStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.function.BiConsumer;

/**
 * Reacts to the replies of accounts-service, one transaction per reply: messageId already processed → nothing; the
 * payment is loaded under a write lock (unknown sagaId = invalid message); the domain applies the transition (a reply
 * that does not fit is ignored and logged); the new state is saved. The saga publishes nothing after a reply.
 */
@Service
public class PaymentSagaService implements PaymentReplyUseCase {

    private static final Logger log = LoggerFactory.getLogger(PaymentSagaService.class);

    private final ProcessedMessagePort processedMessagePort;
    private final PaymentPort paymentPort;
    private final Clock clock;

    public PaymentSagaService(ProcessedMessagePort processedMessagePort, PaymentPort paymentPort, Clock clock) {
        this.processedMessagePort = processedMessagePort;
        this.paymentPort = paymentPort;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void onDebited(PaymentReply reply) {
        handle("AccountDebited", reply, (payment, now) -> payment.onDebited(reply.operationId(), now));
    }

    @Override
    @Transactional
    public void onDebitRejected(PaymentReply reply) {
        handle("AccountDebitRejected", reply,
                (payment, now) -> payment.onDebitRejected(reply.operationId(), reply.reason(), now));
    }

    private void handle(String replyType, PaymentReply reply, BiConsumer<Payment, Instant> transition) {
        if (!processedMessagePort.markProcessed(reply.messageId())) {
            log.info("{} already processed (same messageId), skipped: paymentId={}", replyType, reply.sagaId());
            return;
        }
        Payment payment = paymentPort.findByIdForUpdate(reply.sagaId()).orElseThrow(UnknownPaymentException::new);
        try {
            transition.accept(payment, clock.instant());
        } catch (InvalidTransitionException e) {
            if (payment.status() == PaymentStatus.REQUIRES_ATTENTION) {
                // D-008-02: the saga gave up by timeout; this reply tells what accounts-service really did.
                log.error("{} arrived after the payment gave up by timeout, NOT applied (manual fix needed): "
                                + "paymentId={} operationId={} attentionReason={} correlationId={}",
                        replyType, payment.id(), reply.operationId(), payment.attentionReason(),
                        MDC.get(CorrelationContext.CORRELATION_ID));
                return;
            }
            log.info("{} ignored (duplicate, late or out of order): paymentId={} status={} operationId={}",
                    replyType, payment.id(), payment.status(), reply.operationId());
            return;
        }
        paymentPort.save(payment);
        log.info("{} applied: paymentId={} status={}", replyType, payment.id(), payment.status());
    }
}
