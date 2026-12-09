package com.homebanking.transfers.application.port.in;

import com.homebanking.transfers.domain.Transfer;

import java.util.UUID;

public interface GetTransfersQuery {

    /** @throws com.homebanking.transfers.domain.TransferNotFoundException unknown or not visible to the user */
    Transfer getTransfer(UUID userId, UUID transferId);

    /** Transfers where the user is sender or receiver (by the accounts replica), newest first. */
    TransfersPage listTransfers(UUID userId, int page, int size);
}
