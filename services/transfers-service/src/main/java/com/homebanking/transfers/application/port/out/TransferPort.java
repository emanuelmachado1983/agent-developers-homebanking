package com.homebanking.transfers.application.port.out;

import com.homebanking.transfers.application.port.in.TransfersPage;
import com.homebanking.transfers.domain.Transfer;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransferPort {

    Transfer save(Transfer transfer);

    Optional<Transfer> findById(UUID id);

    /** Loads the transfer under a pessimistic write lock (replies of one saga never interleave). */
    Optional<Transfer> findByIdForUpdate(UUID id);

    /**
     * Ids of the transfers in a waiting state (PENDING, DEBITED, COMPENSATING) with {@code nextTimeoutAt <= now},
     * ordered by {@code nextTimeoutAt}, at most {@code limit}. No lock: each one is re-checked under the lock.
     */
    List<UUID> findDueIds(Instant now, int limit);

    /** Transfers whose source or destination is one of the accounts, newest first. */
    TransfersPage findByAccounts(Collection<String> accountNumbers, int page, int size);
}
