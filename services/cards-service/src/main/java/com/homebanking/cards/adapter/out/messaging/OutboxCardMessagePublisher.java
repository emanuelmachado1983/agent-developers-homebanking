package com.homebanking.cards.adapter.out.messaging;

import com.homebanking.cards.application.port.out.CardMessagePublisher;
import com.homebanking.cards.config.CardTopics;
import com.homebanking.cards.domain.CardPaymentAction;
import com.homebanking.contracts.Topics;
import com.homebanking.contracts.v1.DebitAccount;
import com.homebanking.messaging.outbox.OutboxWriter;
import org.springframework.stereotype.Component;

/**
 * Maps saga actions to the v1 contract records and writes them to the outbox, inside the caller's transaction (never
 * sends to Kafka directly). Commands go to {@code accounts.commands}, key = accountNumber, and name
 * {@code cards.replies} as replyTo. correlationId/causationId come from the MDC (the POST's request, the reply
 * being processed, or the job's payment).
 */
@Component
class OutboxCardMessagePublisher implements CardMessagePublisher {

    private final OutboxWriter outboxWriter;

    OutboxCardMessagePublisher(OutboxWriter outboxWriter) {
        this.outboxWriter = outboxWriter;
    }

    @Override
    public void publish(CardPaymentAction action) {
        switch (action) {
            case CardPaymentAction.SendDebit debit -> outboxWriter.write(Topics.ACCOUNTS_COMMANDS,
                    debit.accountNumber(), new DebitAccount(debit.operationId(), debit.sagaId(),
                            debit.accountNumber(), debit.requestedBy(), debit.amount().amount(),
                            debit.amount().currency().name(), debit.entryType().name(), debit.description()),
                    CardTopics.REPLIES);
            case CardPaymentAction.GaveUp gaveUp -> {
                // The timeout gave up: no message; the ERROR log is the alert.
            }
        }
    }
}
