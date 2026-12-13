package com.homebanking.fixeddeposits.application.port.in;

import com.homebanking.fixeddeposits.domain.FixedDeposit;

import java.util.UUID;

public interface GetFixedDepositsQuery {

    /** @throws com.homebanking.fixeddeposits.domain.FixedDepositNotFoundException unknown or not the user's */
    FixedDeposit getFixedDeposit(UUID userId, UUID id);

    /** The user's deposits, newest first. */
    FixedDepositsPage listFixedDeposits(UUID userId, int page, int size);
}
