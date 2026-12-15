package com.homebanking.loans.application.port.out;

import com.homebanking.loans.domain.AccountReplica;

import java.util.Optional;

public interface AccountReplicaPort {

    Optional<AccountReplica> findByAccountNumber(String accountNumber);

    /** Insert or update by account number. */
    void upsert(AccountReplica account);
}
