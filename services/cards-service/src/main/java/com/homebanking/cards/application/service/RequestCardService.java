package com.homebanking.cards.application.service;

import com.homebanking.cards.application.port.in.RequestCardUseCase;
import com.homebanking.cards.application.port.out.AccountReplicaPort;
import com.homebanking.cards.application.port.out.CardPort;
import com.homebanking.cards.domain.ArsAccountRequiredException;
import com.homebanking.cards.domain.Card;
import com.homebanking.cards.domain.CardAlreadyExistsException;
import com.homebanking.cards.domain.CardPolicy;
import com.homebanking.cards.domain.Currency;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.UUID;

/**
 * Issues the card (D-016-01): the caller owns an ARS account in the replica, then no card yet. The read-then-insert
 * check is only the fast path: the unique constraint on the owner decides under concurrency ({@link CardPort#save}).
 */
@Service
public class RequestCardService implements RequestCardUseCase {

    private static final Logger log = LoggerFactory.getLogger(RequestCardService.class);

    private final AccountReplicaPort replicaPort;
    private final CardPort cardPort;
    private final CardPolicy policy;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public RequestCardService(AccountReplicaPort replicaPort, CardPort cardPort, CardPolicy policy, Clock clock) {
        this.replicaPort = replicaPort;
        this.cardPort = cardPort;
        this.policy = policy;
        this.clock = clock;
    }

    @Override
    @Transactional
    public Card requestCard(UUID ownerId) {
        if (!replicaPort.existsByOwnerAndCurrency(ownerId, Currency.ARS)) {
            throw new ArsAccountRequiredException();
        }
        if (cardPort.findByOwner(ownerId).isPresent()) {
            throw new CardAlreadyExistsException();
        }
        Card card = Card.issue(UUID.randomUUID(), ownerId, String.format("%04d", random.nextInt(10_000)), policy,
                clock.instant());
        Card saved = cardPort.save(card);
        log.info("Card issued: cardId={}", saved.id());
        return saved;
    }
}
