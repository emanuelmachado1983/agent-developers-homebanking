package com.homebanking.cards.application.service;

import com.homebanking.cards.application.port.in.MakePurchaseCommand;
import com.homebanking.cards.application.port.in.MakePurchaseUseCase;
import com.homebanking.cards.application.port.out.CardPort;
import com.homebanking.cards.application.port.out.PurchasePort;
import com.homebanking.cards.domain.Card;
import com.homebanking.cards.domain.CardNotFoundException;
import com.homebanking.cards.domain.CardPolicy;
import com.homebanking.cards.domain.CardStatus;
import com.homebanking.cards.domain.Currency;
import com.homebanking.cards.domain.Merchant;
import com.homebanking.cards.domain.MerchantCatalog;
import com.homebanking.cards.domain.MerchantNotFoundException;
import com.homebanking.cards.domain.Money;
import com.homebanking.cards.domain.Purchase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Synchronous purchase (no saga). Everything that decides the outcome (status, available credit, debt) is read and
 * changed in one transaction under the pessimistic write lock of the card, so two parallel purchases never exceed the
 * available credit.
 */
@Service
public class MakePurchaseService implements MakePurchaseUseCase {

    private static final Logger log = LoggerFactory.getLogger(MakePurchaseService.class);

    private final CardPort cardPort;
    private final PurchasePort purchasePort;
    private final CardStateReader stateReader;
    private final MerchantCatalog catalog;
    private final CardPolicy policy;
    private final Clock clock;

    public MakePurchaseService(CardPort cardPort, PurchasePort purchasePort, CardStateReader stateReader,
                               MerchantCatalog catalog, CardPolicy policy, Clock clock) {
        this.cardPort = cardPort;
        this.purchasePort = purchasePort;
        this.stateReader = stateReader;
        this.catalog = catalog;
        this.policy = policy;
        this.clock = clock;
    }

    @Override
    @Transactional
    public Purchase purchase(MakePurchaseCommand command) {
        Money amount = Money.requested(command.amount(), Currency.ARS);
        // Lock first: the card (debt) is read once, fresh, under its write lock. Ownership is checked on that copy.
        Card card = cardPort.findByIdForUpdate(command.cardId())
                .filter(c -> c.ownerId().equals(command.requestedBy()))
                .orElseThrow(CardNotFoundException::new);
        Merchant merchant = catalog.find(command.merchantId()).orElseThrow(MerchantNotFoundException::new);
        Instant now = clock.instant();
        // Throws InstallmentsNotOfferedException / AmountTooLowForInstallmentsException; nothing is stored yet.
        Purchase purchase = Purchase.create(UUID.randomUUID(), card.id(), merchant, amount,
                command.installments(), now, policy);

        CardStatus status = stateReader.status(card, now);
        card.registerPurchase(amount, status);
        purchasePort.save(purchase);
        cardPort.save(card);
        log.info("Purchase made: cardId={} purchaseId={}", card.id(), purchase.id());
        return purchase;
    }
}
