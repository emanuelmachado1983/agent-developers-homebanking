package com.homebanking.loans.application.port.out;

import com.homebanking.loans.application.port.in.LoansPage;
import com.homebanking.loans.domain.Loan;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LoanPort {

    /**
     * Saves the loan. A new loan is flushed at once: the database allows one {@code PENDING}/{@code ACTIVE}/
     * {@code REQUIRES_ATTENTION} loan per owner, so a concurrent second one fails here.
     *
     * @throws com.homebanking.loans.domain.ActiveLoanExistsException the owner already has an active loan
     */
    Loan save(Loan loan);

    Optional<Loan> findById(UUID id);

    /** Loads the loan under a pessimistic write lock (replies and jobs on one loan never interleave). */
    Optional<Loan> findByIdForUpdate(UUID id);

    /** {@code true} if the owner has a loan that is {@code PENDING}, {@code ACTIVE} or {@code REQUIRES_ATTENTION}. */
    boolean existsActiveByOwner(UUID ownerId);

    /**
     * Ids of the loans waiting for a reply ({@code nextTimeoutAt <= now}), most overdue first, at most {@code limit}.
     * No lock: each one is re-checked under the lock.
     */
    List<UUID> findTimedOutIds(Instant now, int limit);

    /**
     * Ids of the {@code ACTIVE} loans whose oldest unpaid installment may be attempted ({@code nextCollectionAt <=
     * now}), the one waiting longest first, at most {@code limit}. No lock: each one is re-checked under the lock.
     */
    List<UUID> findDueForCollectionIds(Instant now, int limit);

    /** The owner's loans, newest first (deterministic tiebreak). */
    LoansPage findByOwner(UUID ownerId, int page, int size);
}
