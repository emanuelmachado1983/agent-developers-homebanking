package com.homebanking.movements.application.port.out;

import com.homebanking.movements.domain.TransferOutcome;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransferOutcomePort {

    Optional<TransferOutcome> findById(UUID transferId);

    void save(TransferOutcome outcome);

    List<TransferOutcome> findAllById(Collection<UUID> transferIds);
}
