package com.homebanking.transfers.adapter.out.messaging;

import com.homebanking.contracts.Topics;
import com.homebanking.contracts.v1.CreditAccount;
import com.homebanking.contracts.v1.DebitAccount;
import com.homebanking.contracts.v1.TransferCompleted;
import com.homebanking.contracts.v1.TransferFailed;
import com.homebanking.messaging.outbox.OutboxWriter;
import com.homebanking.transfers.application.port.out.TransferMessagePublisher;
import com.homebanking.transfers.domain.TransferAction;
import org.springframework.stereotype.Component;

/**
 * Maps saga actions to the v1 contract records and writes them to the outbox, inside the caller's transaction (never
 * sends to Kafka directly). Keys (docs/EVENTS.md): accountNumber on {@code accounts.commands}, transferId on
 * {@code transfers.events}. Commands name {@code transfers.replies} as replyTo. correlationId/causationId come from
 * the MDC (the POST's request, or the reply being processed).
 */
@Component
class OutboxTransferMessagePublisher implements TransferMessagePublisher {

    private final OutboxWriter outboxWriter;

    OutboxTransferMessagePublisher(OutboxWriter outboxWriter) {
        this.outboxWriter = outboxWriter;
    }

    @Override
    public void publish(TransferAction action) {
        switch (action) {
            case TransferAction.SendDebit debit -> outboxWriter.write(Topics.ACCOUNTS_COMMANDS,
                    debit.accountNumber(), new DebitAccount(debit.operationId(), debit.sagaId(),
                            debit.accountNumber(), debit.requestedBy(), debit.amount().amount(),
                            debit.amount().currency().name(), debit.entryType().name(), debit.description()),
                    Topics.TRANSFERS_REPLIES);
            case TransferAction.SendCredit credit -> outboxWriter.write(Topics.ACCOUNTS_COMMANDS,
                    credit.accountNumber(), new CreditAccount(credit.operationId(), credit.sagaId(),
                            credit.accountNumber(), credit.amount().amount(), credit.amount().currency().name(),
                            credit.entryType().name(), credit.description()),
                    Topics.TRANSFERS_REPLIES);
            case TransferAction.PublishCompleted completed -> outboxWriter.write(Topics.TRANSFERS_EVENTS,
                    completed.transferId().toString(), new TransferCompleted(completed.transferId(),
                            completed.sourceAccountNumber(), completed.destinationAccountNumber(),
                            completed.amount().amount(), completed.amount().currency().name(),
                            completed.completedAt()));
            case TransferAction.PublishFailed failed -> outboxWriter.write(Topics.TRANSFERS_EVENTS,
                    failed.transferId().toString(), new TransferFailed(failed.transferId(),
                            failed.sourceAccountNumber(), failed.destinationAccountNumber(),
                            failed.amount().amount(), failed.amount().currency().name(), failed.reason(),
                            failed.compensated(), failed.failedAt()));
            case TransferAction.RequireAttention attention -> {
                // No message in the contract: the ERROR log (written by the saga) is the alert.
            }
            case TransferAction.GaveUp gaveUp -> {
                // Timeout gave up (SPEC-008, D-008-01): no message either; the ERROR log is the alert.
            }
        }
    }
}
