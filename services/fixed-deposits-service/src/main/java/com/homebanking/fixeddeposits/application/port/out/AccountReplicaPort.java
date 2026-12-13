package com.homebanking.fixeddeposits.application.port.out;

import com.homebanking.fixeddeposits.domain.AccountReplica;

import java.util.Optional;

public interface AccountReplicaPort {

    Optional<AccountReplica> findByAccountNumber(String accountNumber);

    /** Insert or update by account number. */
    void upsert(AccountReplica account);
}
