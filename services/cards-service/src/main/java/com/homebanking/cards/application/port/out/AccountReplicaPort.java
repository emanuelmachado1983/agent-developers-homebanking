package com.homebanking.cards.application.port.out;

import com.homebanking.cards.domain.AccountReplica;
import com.homebanking.cards.domain.Currency;

import java.util.Optional;
import java.util.UUID;

public interface AccountReplicaPort {

    Optional<AccountReplica> findByAccountNumber(String accountNumber);

    boolean existsByOwnerAndCurrency(UUID ownerId, Currency currency);

    /** Insert or update by account number. */
    void upsert(AccountReplica account);
}
