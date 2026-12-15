package com.homebanking.loans.adapter.out.messaging;

import com.homebanking.contracts.Topics;
import com.homebanking.contracts.v1.CreditAccount;
import com.homebanking.contracts.v1.DebitAccount;
import com.homebanking.loans.application.port.out.LoanMessagePublisher;
import com.homebanking.loans.config.LoanTopics;
import com.homebanking.loans.domain.LoanAction;
import com.homebanking.messaging.outbox.OutboxWriter;
import org.springframework.stereotype.Component;

/**
 * Maps saga actions to the v1 contract records and writes them to the outbox, inside the caller's transaction (never
 * sends to Kafka directly). Commands go to {@code accounts.commands}, key = accountNumber, and name
 * {@code loans.replies} as replyTo. correlationId/causationId come from the MDC (the POST's request, the reply being
 * processed, or the job's loan).
 */
@Component
class OutboxLoanMessagePublisher implements LoanMessagePublisher {

    private final OutboxWriter outboxWriter;

    OutboxLoanMessagePublisher(OutboxWriter outboxWriter) {
        this.outboxWriter = outboxWriter;
    }

    @Override
    public void publish(LoanAction action) {
        switch (action) {
            case LoanAction.SendDebit debit -> outboxWriter.write(Topics.ACCOUNTS_COMMANDS,
                    debit.accountNumber(), new DebitAccount(debit.operationId(), debit.sagaId(),
                            debit.accountNumber(), debit.requestedBy(), debit.amount().amount(),
                            debit.amount().currency().name(), debit.entryType().name(), debit.description()),
                    LoanTopics.REPLIES);
            case LoanAction.SendCredit credit -> outboxWriter.write(Topics.ACCOUNTS_COMMANDS,
                    credit.accountNumber(), new CreditAccount(credit.operationId(), credit.sagaId(),
                            credit.accountNumber(), credit.amount().amount(), credit.amount().currency().name(),
                            credit.entryType().name(), credit.description()),
                    LoanTopics.REPLIES);
            case LoanAction.RequireAttention attention -> {
                // No message in the contract: the ERROR log (written by the saga) is the alert.
            }
            case LoanAction.GaveUp gaveUp -> {
                // The timeout gave up: no message either; the ERROR log is the alert.
            }
        }
    }
}
