package com.homebanking.fixeddeposits.application.service;

import com.homebanking.fixeddeposits.application.port.in.FixedDepositsPage;
import com.homebanking.fixeddeposits.application.port.in.GetFixedDepositsQuery;
import com.homebanking.fixeddeposits.application.port.out.FixedDepositPort;
import com.homebanking.fixeddeposits.domain.FixedDeposit;
import com.homebanking.fixeddeposits.domain.FixedDepositNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Visibility: the owner only. Another user's deposit answers exactly like a missing one. */
@Service
public class FixedDepositQueryService implements GetFixedDepositsQuery {

    private final FixedDepositPort depositPort;

    public FixedDepositQueryService(FixedDepositPort depositPort) {
        this.depositPort = depositPort;
    }

    @Override
    @Transactional(readOnly = true)
    public FixedDeposit getFixedDeposit(UUID userId, UUID id) {
        return depositPort.findById(id).filter(d -> d.ownerId().equals(userId))
                .orElseThrow(FixedDepositNotFoundException::new);
    }

    @Override
    @Transactional(readOnly = true)
    public FixedDepositsPage listFixedDeposits(UUID userId, int page, int size) {
        return depositPort.findByOwner(userId, page, size);
    }
}
