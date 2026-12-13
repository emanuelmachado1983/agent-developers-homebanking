package com.homebanking.fixeddeposits.adapter.out.messaging;

import com.homebanking.contracts.Topics;
import com.homebanking.contracts.v1.CreditAccount;
import com.homebanking.contracts.v1.DebitAccount;
import com.homebanking.fixeddeposits.application.port.out.FixedDepositMessagePublisher;
import com.homebanking.fixeddeposits.config.FixedDepositTopics;
import com.homebanking.fixeddeposits.domain.FixedDepositAction;
import com.homebanking.messaging.outbox.OutboxWriter;
import org.springframework.stereotype.Component;

/**
 * Maps saga actions to the v1 contract records and writes them to the outbox, inside the caller's transaction (never
 * sends to Kafka directly). Commands go to {@code accounts.commands}, key = accountNumber, and name
 * {@code fixed-deposits.replies} as replyTo. correlationId/causationId come from the MDC (the POST's request, the
 * reply being processed, or the job's deposit).
 */
@Component
class OutboxFixedDepositMessagePublisher implements FixedDepositMessagePublisher {

    private final OutboxWriter outboxWriter;

    OutboxFixedDepositMessagePublisher(OutboxWriter outboxWriter) {
        this.outboxWriter = outboxWriter;
    }

    @Override
    public void publish(FixedDepositAction action) {
        switch (action) {
            case FixedDepositAction.SendDebit debit -> outboxWriter.write(Topics.ACCOUNTS_COMMANDS,
                    debit.accountNumber(), new DebitAccount(debit.operationId(), debit.sagaId(),
                            debit.accountNumber(), debit.requestedBy(), debit.amount().amount(),
                            debit.amount().currency().name(), debit.entryType().name(), debit.description()),
                    FixedDepositTopics.REPLIES);
            case FixedDepositAction.SendCredit credit -> outboxWriter.write(Topics.ACCOUNTS_COMMANDS,
                    credit.accountNumber(), new CreditAccount(credit.operationId(), credit.sagaId(),
                            credit.accountNumber(), credit.amount().amount(), credit.amount().currency().name(),
                            credit.entryType().name(), credit.description()),
                    FixedDepositTopics.REPLIES);
            case FixedDepositAction.RequireAttention attention -> {
                // No message in the contract: the ERROR log (written by the saga) is the alert.
            }
            case FixedDepositAction.GaveUp gaveUp -> {
                // The timeout gave up: no message either; the ERROR log is the alert.
            }
        }
    }
}
