package com.homebanking.movements.adapter.out.persistence;

import com.homebanking.movements.domain.TransferOutcome;
import com.homebanking.movements.domain.TransferStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** How a transfer ended. The failure reason is deliberately not stored. */
@Entity
@Table(name = "transfer_outcome")
class TransferOutcomeJpaEntity {

    @Id
    @Column(name = "transfer_id", nullable = false)
    private UUID transferId;

    @Column(name = "source_account_number", nullable = false, length = 255)
    private String sourceAccountNumber;

    @Column(name = "destination_account_number", nullable = false, length = 255)
    private String destinationAccountNumber;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "compensated", nullable = false)
    private boolean compensated;

    @Column(name = "finished_at", nullable = false)
    private Instant finishedAt;

    protected TransferOutcomeJpaEntity() {
    }

    static TransferOutcomeJpaEntity from(TransferOutcome outcome) {
        TransferOutcomeJpaEntity entity = new TransferOutcomeJpaEntity();
        entity.transferId = outcome.transferId();
        entity.sourceAccountNumber = outcome.sourceAccountNumber();
        entity.destinationAccountNumber = outcome.destinationAccountNumber();
        entity.status = outcome.status().name();
        entity.compensated = outcome.compensated();
        entity.finishedAt = outcome.finishedAt();
        return entity;
    }

    TransferOutcome toDomain() {
        return new TransferOutcome(transferId, sourceAccountNumber, destinationAccountNumber,
                TransferStatus.valueOf(status), compensated, finishedAt);
    }
}
