package com.homebanking.cards.application.port.out;

import com.homebanking.cards.domain.Card;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CardPort {

    /**
     * Saves the card. A new card is flushed at once: the unique "one card per owner" constraint must fail here.
     *
     * @throws com.homebanking.cards.domain.CardAlreadyExistsException the owner already has a card
     */
    Card save(Card card);

    Optional<Card> findById(UUID id);

    /** Loads the card under a pessimistic write lock (purchases, closing and payment outcomes never interleave). */
    Optional<Card> findByIdForUpdate(UUID id);

    Optional<Card> findByOwner(UUID ownerId);

    /** Ids of the cards with {@code nextClosingAt <= now}, the most overdue first, at most {@code limit}. No lock. */
    List<UUID> findDueForClosingIds(Instant now, int limit);
}
