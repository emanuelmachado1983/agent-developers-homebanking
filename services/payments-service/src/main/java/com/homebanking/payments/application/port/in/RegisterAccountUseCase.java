package com.homebanking.payments.application.port.in;

import com.homebanking.payments.domain.AccountReplica;

public interface RegisterAccountUseCase {

    /** Idempotent upsert of the replica from {@code AccountOpened.v1}; a message already processed does nothing. */
    void register(String messageId, AccountReplica account);
}
