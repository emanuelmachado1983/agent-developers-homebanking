package com.homebanking.transfers.application.port.in;

import com.homebanking.transfers.domain.AccountReplica;

public interface RegisterAccountUseCase {

    /** Idempotent upsert of the replica from {@code AccountOpened.v1}; a message already processed does nothing. */
    void register(String messageId, AccountReplica account);
}
