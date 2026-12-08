package com.homebanking.accounts.application.port.out;

import com.homebanking.accounts.domain.OperationOutcome;

import java.util.Optional;
import java.util.UUID;

/** Outcomes of debit/credit commands by {@code operationId} (second idempotency level). */
public interface OperationLogPort {

    Optional<OperationOutcome> find(UUID operationId);

    void save(OperationOutcome outcome);
}
