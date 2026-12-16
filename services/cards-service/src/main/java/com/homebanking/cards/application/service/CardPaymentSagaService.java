package com.homebanking.cards.application.service;

import com.homebanking.cards.application.port.in.CardPaymentReply;
import com.homebanking.cards.application.port.in.CardPaymentReplyUseCase;
import com.homebanking.cards.application.port.in.UnknownCardPaymentException;
import com.homebanking.cards.application.port.out.CardPaymentPort;
import com.homebanking.cards.application.port.out.CardPort;
import com.homebanking.cards.application.port.out.ProcessedMessagePort;
import com.homebanking.cards.domain.Card;
import com.homebanking.cards.domain.CardPayment;
import com.homebanking.cards.domain.CardPaymentStatus;
import com.homebanking.cards.domain.InvalidTransitionException;
import com.homebanking.messaging.correlation.CorrelationContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.function.BiConsumer;

/**
 * Reacts to the replies of accounts-service, one transaction per reply: messageId already processed → nothing; the
 * payment is loaded under a write lock (unknown sagaId = invalid message); the domain applies the transition (a reply
 * that does not fit is ignored and logged); when the payment completes, the card is locked (always after the payment,
 * so locks are taken in one order) and its debt goes down in the same transaction. Nothing is published.
 */
@Service
public class CardPaymentSagaService implements CardPaymentReplyUseCase {

    private static final Logger log = LoggerFactory.getLogger(CardPaymentSagaService.class);

    private final ProcessedMessagePort processedMessagePort;
    private final CardPaymentPort paymentPort;
    private final CardPort cardPort;
    private final Clock clock;

    public CardPaymentSagaService(ProcessedMessagePort processedMessagePort, CardPaymentPort paymentPort,
                                  CardPort cardPort, Clock clock) {
        this.processedMessagePort = processedMessagePort;
        this.paymentPort = paymentPort;
        this.cardPort = cardPort;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void onDebited(CardPaymentReply reply) {
        handle("AccountDebited", reply, (payment, now) -> payment.onDebited(reply.operationId(), now), true);
    }

    @Override
    @Transactional
    public void onDebitRejected(CardPaymentReply reply) {
        handle("AccountDebitRejected", reply,
                (payment, now) -> payment.onDebitRejected(reply.operationId(), reply.reason(), now), false);
    }

    private void handle(String replyType, CardPaymentReply reply,
                        BiConsumer<CardPayment, java.time.Instant> transition, boolean completes) {
        if (!processedMessagePort.markProcessed(reply.messageId())) {
            log.info("{} already processed (same messageId), skipped: paymentId={}", replyType, reply.sagaId());
            return;
        }
        CardPayment payment = paymentPort.findByIdForUpdate(reply.sagaId())
                .orElseThrow(UnknownCardPaymentException::new);
        try {
            transition.accept(payment, clock.instant());
        } catch (InvalidTransitionException e) {
            if (payment.status() == CardPaymentStatus.REQUIRES_ATTENTION) {
                // D-008-02: the saga gave up by timeout; this reply tells what accounts-service really did.
                log.error("{} arrived after the card payment gave up by timeout, NOT applied (manual fix needed): "
                                + "paymentId={} operationId={} attentionReason={} correlationId={}",
                        replyType, payment.id(), reply.operationId(), payment.attentionReason(),
                        MDC.get(CorrelationContext.CORRELATION_ID));
                return;
            }
            log.info("{} ignored (duplicate, late or out of order): paymentId={} status={} operationId={}",
                    replyType, payment.id(), payment.status(), reply.operationId());
            return;
        }
        if (completes) {
            Card card = cardPort.findByIdForUpdate(payment.cardId()).orElseThrow(UnknownCardPaymentException::new);
            card.onPaymentCompleted(payment.amount());
            cardPort.save(card);
        }
        paymentPort.save(payment);
        log.info("{} applied: paymentId={} status={}", replyType, payment.id(), payment.status());
    }
}
