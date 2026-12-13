package com.homebanking.fixeddeposits.adapter.in.web;

import com.homebanking.fixeddeposits.domain.FixedDeposit;

import java.util.UUID;

/** Body of the 202: the id to follow and the initial status. */
record FixedDepositAcceptedResponse(UUID id, String status) {

    static FixedDepositAcceptedResponse from(FixedDeposit deposit) {
        return new FixedDepositAcceptedResponse(deposit.id(), deposit.status().name());
    }
}
