package com.homebanking.cards.application.service;

import com.homebanking.cards.application.port.in.CardQuery;
import com.homebanking.cards.application.port.in.CardView;
import com.homebanking.cards.application.port.in.PageResult;
import com.homebanking.cards.application.port.out.CardPaymentPort;
import com.homebanking.cards.application.port.out.CardPort;
import com.homebanking.cards.application.port.out.PurchasePort;
import com.homebanking.cards.application.port.out.StatementPort;
import com.homebanking.cards.domain.Card;
import com.homebanking.cards.domain.CardNotFoundException;
import com.homebanking.cards.domain.CardPayment;
import com.homebanking.cards.domain.CardPaymentNotFoundException;
import com.homebanking.cards.domain.Currency;
import com.homebanking.cards.domain.Merchant;
import com.homebanking.cards.domain.MerchantCatalog;
import com.homebanking.cards.domain.Money;
import com.homebanking.cards.domain.Purchase;
import com.homebanking.cards.domain.Statement;
import com.homebanking.cards.domain.StatementNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Visibility: the owner only. Another user's card answers exactly like a missing one, and so do its children. */
@Service
public class CardQueryService implements CardQuery {

    private final CardPort cardPort;
    private final PurchasePort purchasePort;
    private final StatementPort statementPort;
    private final CardPaymentPort paymentPort;
    private final CardStateReader stateReader;
    private final MerchantCatalog catalog;
    private final Clock clock;

    public CardQueryService(CardPort cardPort, PurchasePort purchasePort, StatementPort statementPort,
                            CardPaymentPort paymentPort, CardStateReader stateReader, MerchantCatalog catalog,
                            Clock clock) {
        this.cardPort = cardPort;
        this.purchasePort = purchasePort;
        this.statementPort = statementPort;
        this.paymentPort = paymentPort;
        this.stateReader = stateReader;
        this.catalog = catalog;
        this.clock = clock;
    }

    @Override
    public List<Merchant> merchants() {
        return catalog.all();
    }

    @Override
    @Transactional(readOnly = true)
    public List<CardView> listCards(UUID userId) {
        return cardPort.findByOwner(userId).map(this::view).map(List::of).orElse(List.of());
    }

    @Override
    @Transactional(readOnly = true)
    public CardView getCard(UUID userId, UUID cardId) {
        return view(ownedCard(userId, cardId));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResult<Purchase> listPurchases(UUID userId, UUID cardId, int page, int size) {
        return purchasePort.findByCard(ownedCard(userId, cardId).id(), page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResult<Statement> listStatements(UUID userId, UUID cardId, int page, int size) {
        return statementPort.findByCard(ownedCard(userId, cardId).id(), page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public Statement getStatement(UUID userId, UUID cardId, int number) {
        Card card = ownedCard(userId, cardId);
        return statementPort.findByCardAndNumber(card.id(), number).orElseThrow(StatementNotFoundException::new);
    }

    @Override
    @Transactional(readOnly = true)
    public CardPayment getPayment(UUID userId, UUID cardId, UUID paymentId) {
        Card card = ownedCard(userId, cardId);
        return paymentPort.findById(paymentId).filter(p -> p.cardId().equals(card.id()))
                .orElseThrow(CardPaymentNotFoundException::new);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResult<CardPayment> listPayments(UUID userId, UUID cardId, int page, int size) {
        return paymentPort.findByCard(ownedCard(userId, cardId).id(), page, size);
    }

    private Card ownedCard(UUID userId, UUID cardId) {
        return cardPort.findById(cardId).filter(c -> c.ownerId().equals(userId))
                .orElseThrow(CardNotFoundException::new);
    }

    private CardView view(Card card) {
        Instant now = clock.instant();
        Money unbilled = Money.zero(Currency.ARS);
        for (Purchase purchase : purchasePort.findWithUnbilledInstallments(card.id())) {
            unbilled = unbilled.plus(purchase.unbilledAmount());
        }
        Optional<Statement> last = stateReader.lastStatement(card);
        CardView.LastStatement lastView = last.map(s -> {
            Money paid = stateReader.paidSinceClosing(s);
            return new CardView.LastStatement(s, paid, s.totalBalance().minusFloorZero(paid),
                    !s.minimumPayment().isGreaterThan(paid));
        }).orElse(null);
        return new CardView(card, stateReader.status(card, now), card.availableCredit(), unbilled,
                last.map(Statement::closingAt).orElse(card.issuedAt()), lastView);
    }
}
