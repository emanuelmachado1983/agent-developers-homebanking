package com.homebanking.cards.application.port.out;

import com.homebanking.cards.application.port.in.PageResult;
import com.homebanking.cards.domain.CardPayment;
import com.homebanking.cards.domain.Money;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CardPaymentPort {

    CardPayment save(CardPayment payment);

    Optional<CardPayment> findById(UUID id);

    /** Loads the payment under a pessimistic write lock (replies and the timeout job never interleave). */
    Optional<CardPayment> findByIdForUpdate(UUID id);

    boolean existsPending(UUID cardId);

    /**
     * Ids of the {@code PENDING} payments with {@code nextTimeoutAt <= now}, ordered by {@code nextTimeoutAt}, at
     * most {@code limit}. No lock: each one is re-checked under the lock.
     */
    List<UUID> findTimedOutIds(Instant now, int limit);

    /** Σ COMPLETED payments with {@code createdAt > after}. */
    Money sumCompletedAfter(UUID cardId, Instant after);

    /** Σ COMPLETED payments with {@code after < createdAt <= until}. */
    Money sumCompletedBetween(UUID cardId, Instant after, Instant until);

    /** COMPLETED payments with {@code after < createdAt <= until}, oldest first. */
    List<CardPayment> findCompletedBetween(UUID cardId, Instant after, Instant until);

    /** The card's payments, newest first (deterministic tiebreak). */
    PageResult<CardPayment> findByCard(UUID cardId, int page, int size);
}
