package com.homebanking.transfers.adapter.in.web;

import com.homebanking.transfers.domain.Money;
import com.homebanking.transfers.domain.Transfer;

import java.time.Instant;
import java.util.UUID;

record TransferResponse(UUID id, String sourceAccountNumber, String destinationAccountNumber, String amount,
                        String currency, String description, String status, String failureReason, Instant createdAt,
                        Instant updatedAt) {

    static TransferResponse from(Transfer transfer) {
        return new TransferResponse(transfer.id(), transfer.sourceAccountNumber(),
                transfer.destinationAccountNumber(),
                transfer.amount().amount().setScale(Money.SCALE, Money.ROUNDING).toPlainString(),
                transfer.amount().currency().name(), transfer.description(), transfer.status().name(),
                transfer.failureReason(), transfer.createdAt(), transfer.updatedAt());
    }
}
