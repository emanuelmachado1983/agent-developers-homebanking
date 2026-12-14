package com.homebanking.payments.adapter.out.messaging;

import com.homebanking.contracts.Topics;
import com.homebanking.contracts.v1.DebitAccount;
import com.homebanking.messaging.outbox.OutboxWriter;
import com.homebanking.payments.application.port.out.PaymentMessagePublisher;
import com.homebanking.payments.config.PaymentTopics;
import com.homebanking.payments.domain.PaymentAction;
import org.springframework.stereotype.Component;

/**
 * Maps saga actions to the v1 contract records and writes them to the outbox, inside the caller's transaction (never
 * sends to Kafka directly). Commands go to {@code accounts.commands}, key = accountNumber, and name
 * {@code payments.replies} as replyTo. correlationId/causationId come from the MDC (the POST's request, the reply
 * being processed, or the job's payment).
 */
@Component
class OutboxPaymentMessagePublisher implements PaymentMessagePublisher {

    private final OutboxWriter outboxWriter;

    OutboxPaymentMessagePublisher(OutboxWriter outboxWriter) {
        this.outboxWriter = outboxWriter;
    }

    @Override
    public void publish(PaymentAction action) {
        switch (action) {
            case PaymentAction.SendDebit debit -> outboxWriter.write(Topics.ACCOUNTS_COMMANDS,
                    debit.accountNumber(), new DebitAccount(debit.operationId(), debit.sagaId(),
                            debit.accountNumber(), debit.requestedBy(), debit.amount().amount(),
                            debit.amount().currency().name(), debit.entryType().name(), debit.description()),
                    PaymentTopics.REPLIES);
            case PaymentAction.GaveUp gaveUp -> {
                // The timeout gave up: no message; the ERROR log is the alert.
            }
        }
    }
}
