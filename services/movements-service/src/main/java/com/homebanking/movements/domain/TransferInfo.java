package com.homebanking.movements.domain;

import java.util.UUID;

/** The transfer a movement belongs to, as shown in the statement. */
public record TransferInfo(UUID transferId, String counterpartyAccountNumber, TransferStatus status) {

    /**
     * @param outcome how the transfer ended, or {@code null} if that is not known (yet): the transfer is then
     *                {@code IN_PROGRESS} and the counterparty unknown
     * @return the info of a transfer movement; {@code null} for entries that are not part of a transfer
     */
    public static TransferInfo of(Movement movement, TransferOutcome outcome) {
        if (!movement.entryType().isTransfer()) {
            return null;
        }
        if (outcome == null) {
            return new TransferInfo(movement.transferId(), null, TransferStatus.IN_PROGRESS);
        }
        String counterparty = movement.entryType() == EntryType.TRANSFER_IN
                ? outcome.sourceAccountNumber()
                : outcome.destinationAccountNumber();
        return new TransferInfo(movement.transferId(), counterparty, outcome.status());
    }
}
