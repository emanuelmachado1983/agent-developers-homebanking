package com.homebanking.cards.application.service;

import com.homebanking.cards.application.port.out.CardPaymentPort;
import com.homebanking.cards.application.port.out.StatementPort;
import com.homebanking.cards.domain.Card;
import com.homebanking.cards.domain.CardStatus;
import com.homebanking.cards.domain.Money;
import com.homebanking.cards.domain.Statement;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;

/**
 * Derives what is never stored: the card status (D-016-05) and the outstanding of the last statement. Runs inside the
 * caller's transaction (under the card's lock when the result decides a change).
 */
@Component
class CardStateReader {

    private final StatementPort statementPort;
    private final CardPaymentPort paymentPort;

    CardStateReader(StatementPort statementPort, CardPaymentPort paymentPort) {
        this.statementPort = statementPort;
        this.paymentPort = paymentPort;
    }

    /**
     * {@code BLOCKED} when the most recent statement with {@code dueAt <= now} has a minimum payment above what was
     * paid (COMPLETED, created) after its closing; otherwise {@code ACTIVE}. A newer statement falling due decides.
     */
    CardStatus status(Card card, Instant now) {
        Optional<Statement> due = statementPort.findLatestDueAtOrBefore(card.id(), now);
        if (due.isEmpty()) {
            return CardStatus.ACTIVE;
        }
        Money paid = paymentPort.sumCompletedAfter(card.id(), due.get().closingAt());
        return due.get().minimumPayment().isGreaterThan(paid) ? CardStatus.BLOCKED : CardStatus.ACTIVE;
    }

    Optional<Statement> lastStatement(Card card) {
        if (card.statementsClosed() == 0) {
            return Optional.empty();
        }
        return statementPort.findByCardAndNumber(card.id(), card.statementsClosed());
    }

    Money paidSinceClosing(Statement statement) {
        return paymentPort.sumCompletedAfter(statement.cardId(), statement.closingAt());
    }

    /** {@code last.totalBalance - Σ COMPLETED payments created after its closing} (never negative). */
    Money outstanding(Statement last) {
        return last.totalBalance().minusFloorZero(paidSinceClosing(last));
    }
}
