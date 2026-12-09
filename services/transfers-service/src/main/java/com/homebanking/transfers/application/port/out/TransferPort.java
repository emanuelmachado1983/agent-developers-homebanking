package com.homebanking.transfers.application.port.out;

import com.homebanking.transfers.application.port.in.TransfersPage;
import com.homebanking.transfers.domain.Transfer;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface TransferPort {

    Transfer save(Transfer transfer);

    Optional<Transfer> findById(UUID id);

    /** Loads the transfer under a pessimistic write lock (replies of one saga never interleave). */
    Optional<Transfer> findByIdForUpdate(UUID id);

    /** Transfers whose source or destination is one of the accounts, newest first. */
    TransfersPage findByAccounts(Collection<String> accountNumbers, int page, int size);
}
