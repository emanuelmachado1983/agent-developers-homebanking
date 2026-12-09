package com.homebanking.transfers.adapter.in.web;

import com.homebanking.transfers.domain.Transfer;

import java.util.UUID;

/** Body of the 202: the id to follow and the initial status. */
record TransferAcceptedResponse(UUID id, String status) {

    static TransferAcceptedResponse from(Transfer transfer) {
        return new TransferAcceptedResponse(transfer.id(), transfer.status().name());
    }
}
