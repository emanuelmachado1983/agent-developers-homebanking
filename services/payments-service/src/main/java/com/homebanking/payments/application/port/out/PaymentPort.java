package com.homebanking.payments.application.port.out;

import com.homebanking.payments.application.port.in.PaymentsPage;
import com.homebanking.payments.domain.Payment;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentPort {

    Payment save(Payment payment);

    Optional<Payment> findById(UUID id);

    /** Loads the payment under a pessimistic write lock (replies and the timeout job never interleave). */
    Optional<Payment> findByIdForUpdate(UUID id);

    /**
     * Ids of the {@code PENDING} payments with {@code nextTimeoutAt <= now}, ordered by {@code nextTimeoutAt}, at
     * most {@code limit}. No lock: each one is re-checked under the lock.
     */
    List<UUID> findTimedOutIds(Instant now, int limit);

    /** The owner's payments, newest first (deterministic tiebreak). */
    PaymentsPage findByOwner(UUID ownerId, int page, int size);
}
