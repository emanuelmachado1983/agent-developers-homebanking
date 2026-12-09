package com.homebanking.transfers.application.port.out;

import com.homebanking.transfers.domain.AccountReplica;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccountReplicaPort {

    Optional<AccountReplica> findByAccountNumber(String accountNumber);

    List<AccountReplica> findByOwnerId(UUID ownerId);

    /** Insert or update by account number. */
    void upsert(AccountReplica account);
}
