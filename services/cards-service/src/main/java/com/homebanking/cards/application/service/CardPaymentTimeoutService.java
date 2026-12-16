package com.homebanking.cards.application.service;

import com.homebanking.cards.application.port.in.CardPaymentTimeoutUseCase;
import com.homebanking.cards.application.port.out.CardMessagePublisher;
import com.homebanking.cards.application.port.out.CardPaymentPort;
import com.homebanking.cards.domain.CardPayment;
import com.homebanking.cards.domain.CardPaymentAction;
import com.homebanking.cards.domain.CardPaymentStatus;
import com.homebanking.cards.domain.TimeoutPolicy;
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
 * Saga timeouts (SPEC-008 rules, step PENDING). A timeout never decides an outcome: it re-sends the same command (same
 * operationId; accounts-service is idempotent by it) and, when the attempts run out, gives up with
 * REQUIRES_ATTENTION. Each due payment is handled in its own transaction, under the same pessimistic write lock as the
 * replies and re-checked under it (a reply that arrived meanwhile wins).
 */
@Service
public class CardPaymentTimeoutService implements CardPaymentTimeoutUseCase {

    private static final Logger log = LoggerFactory.getLogger(CardPaymentTimeoutService.class);

    private final CardPaymentPort paymentPort;
    private final CardMessagePublisher publisher;
    private final Clock clock;
    private final TimeoutPolicy policy;
    private final int batchSize;
    private final TransactionTemplate transactionTemplate;

    public CardPaymentTimeoutService(CardPaymentPort paymentPort, CardMessagePublisher publisher, Clock clock,
                                 TimeoutPolicy policy, SagaTimeoutSettings settings,
                                 PlatformTransactionManager transactionManager) {
        this.paymentPort = paymentPort;
        this.publisher = publisher;
        this.clock = clock;
        this.policy = policy;
        this.batchSize = settings.timeoutBatchSize();
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public int resendDueCommands() {
        List<UUID> due = paymentPort.findTimedOutIds(clock.instant(), batchSize);
        int changed = 0;
        for (UUID id : due) {
            try {
                if (Boolean.TRUE.equals(transactionTemplate.execute(status -> handle(id)))) {
                    changed++;
                }
            } catch (RuntimeException e) {
                log.error("Saga timeout failed for paymentId={}, the others continue", id, e);
            }
        }
        return changed;
    }

    private boolean handle(UUID id) {
        Optional<CardPayment> found = paymentPort.findByIdForUpdate(id);
        if (found.isEmpty()) {
            return false;
        }
        CardPayment payment = found.get();
        try (JobCorrelation ignored = new JobCorrelation(payment)) {
            CardPaymentStatus status = payment.status();
            Optional<CardPaymentAction> action = payment.onTimeout(clock.instant(), policy);
            if (action.isEmpty()) {
                return false; // re-check under the lock: a reply got there first
            }
            paymentPort.save(payment);
            String correlationId = payment.correlationId();
            switch (action.get()) {
                case CardPaymentAction.GaveUp gaveUp -> CardPaymentAlerts.afterCommit(() -> log.error(
                        "Card payment REQUIRES_ATTENTION: saga gave up after timeouts, state unknown: "
                                + "paymentId={} state={} attentionReason={} correlationId={}",
                        gaveUp.paymentId(), gaveUp.waitingIn(), gaveUp.reason(), correlationId));
                case CardPaymentAction resend -> {
                    publisher.publish(resend);
                    log.warn("Saga step timed out, command re-sent: paymentId={} state={} attempt={} "
                            + "correlationId={}", payment.id(), status, payment.stepAttempts(), correlationId);
                }
            }
            return true;
        }
    }
}
