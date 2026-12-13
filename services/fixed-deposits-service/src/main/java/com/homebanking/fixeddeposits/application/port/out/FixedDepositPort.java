package com.homebanking.fixeddeposits.application.port.out;

import com.homebanking.fixeddeposits.application.port.in.FixedDepositsPage;
import com.homebanking.fixeddeposits.domain.FixedDeposit;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FixedDepositPort {

    FixedDeposit save(FixedDeposit deposit);

    Optional<FixedDeposit> findById(UUID id);

    /** Loads the deposit under a pessimistic write lock (replies and jobs on one deposit never interleave). */
    Optional<FixedDeposit> findByIdForUpdate(UUID id);

    /**
     * Ids of the deposits in a waiting state (PENDING, MATURING) with {@code nextTimeoutAt <= now}, ordered by
     * {@code nextTimeoutAt}, at most {@code limit}. No lock: each one is re-checked under the lock.
     */
    List<UUID> findTimedOutIds(Instant now, int limit);

    /**
     * Ids of the {@code ACTIVE} deposits with {@code maturesAt <= now}, ordered by {@code maturesAt}, at most
     * {@code limit}. No lock: each one is re-checked under the lock.
     */
    List<UUID> findMaturedIds(Instant now, int limit);

    /** The owner's deposits, newest first (deterministic tiebreak). */
    FixedDepositsPage findByOwner(UUID ownerId, int page, int size);
}
