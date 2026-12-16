package com.homebanking.cards.application.service;

import com.homebanking.cards.application.port.in.StatementClosingUseCase;
import com.homebanking.cards.application.port.out.CardPaymentPort;
import com.homebanking.cards.application.port.out.CardPort;
import com.homebanking.cards.application.port.out.PurchasePort;
import com.homebanking.cards.application.port.out.StatementPort;
import com.homebanking.cards.domain.Card;
import com.homebanking.cards.domain.CardPayment;
import com.homebanking.cards.domain.CardPolicy;
import com.homebanking.cards.domain.Currency;
import com.homebanking.cards.domain.Money;
import com.homebanking.cards.domain.Purchase;
import com.homebanking.cards.domain.Statement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Closing job (SPEC-016): every card whose {@code nextClosingAt} passed, each in its own transaction: lock, re-check
 * under the lock, close exactly one statement with the closing date the card should have had, advance
 * {@code nextClosingAt}. A card with a PENDING payment is skipped this run (its payment may still change the period).
 * Cards behind by several cycles catch up one statement per run.
 */
@Service
public class StatementClosingService implements StatementClosingUseCase {

    private static final Logger log = LoggerFactory.getLogger(StatementClosingService.class);

    private final CardPort cardPort;
    private final PurchasePort purchasePort;
    private final StatementPort statementPort;
    private final CardPaymentPort paymentPort;
    private final CardPolicy policy;
    private final Clock clock;
    private final int batchSize;
    private final TransactionTemplate transactionTemplate;

    public StatementClosingService(CardPort cardPort, PurchasePort purchasePort, StatementPort statementPort,
                                   CardPaymentPort paymentPort, CardPolicy policy, Clock clock,
                                   SagaTimeoutSettings settings, PlatformTransactionManager transactionManager) {
        this.cardPort = cardPort;
        this.purchasePort = purchasePort;
        this.statementPort = statementPort;
        this.paymentPort = paymentPort;
        this.policy = policy;
        this.clock = clock;
        this.batchSize = settings.closingBatchSize();
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public int closeDueStatements() {
        List<UUID> due = cardPort.findDueForClosingIds(clock.instant(), batchSize);
        int closed = 0;
        for (UUID id : due) {
            try {
                if (Boolean.TRUE.equals(transactionTemplate.execute(status -> handle(id)))) {
                    closed++;
                }
            } catch (RuntimeException e) {
                log.error("Statement closing failed for cardId={}, the others continue", id, e);
            }
        }
        return closed;
    }

    private boolean handle(UUID id) {
        Optional<Card> found = cardPort.findByIdForUpdate(id);
        if (found.isEmpty()) {
            return false;
        }
        Card card = found.get();
        if (card.nextClosingAt().isAfter(clock.instant())) {
            return false; // re-check under the lock: another run got there first
        }
        if (paymentPort.existsPending(card.id())) {
            log.info("Statement closing postponed, a payment is PENDING: cardId={}", card.id());
            return false;
        }
        Statement previous = card.statementsClosed() == 0 ? null
                : statementPort.findByCardAndNumber(card.id(), card.statementsClosed()).orElseThrow(
                () -> new IllegalStateException("previous statement missing"));
        Instant periodStart = previous == null ? card.issuedAt() : previous.closingAt();
        Money paidInPreviousDueWindow = previous == null ? Money.zero(Currency.ARS)
                : paymentPort.sumCompletedBetween(card.id(), previous.closingAt(), previous.dueAt());
        List<CardPayment> paymentsInPeriod =
                paymentPort.findCompletedBetween(card.id(), periodStart, card.nextClosingAt());
        List<Purchase> unbilled = purchasePort.findWithUnbilledInstallments(card.id());

        Statement statement = Statement.close(policy, card, previous, unbilled, paymentsInPeriod,
                paidInPreviousDueWindow);
        statementPort.save(statement);
        purchasePort.saveAll(unbilled);
        card.onStatementClosed(statement, policy);
        cardPort.save(card);
        log.info("Statement closed: cardId={} number={}", card.id(), statement.number());
        return true;
    }
}
