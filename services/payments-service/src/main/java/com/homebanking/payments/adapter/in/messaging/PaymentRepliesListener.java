package com.homebanking.payments.adapter.in.messaging;

import com.homebanking.contracts.v1.AccountDebitRejected;
import com.homebanking.contracts.v1.AccountDebited;
import com.homebanking.messaging.EnvelopeHeaders;
import com.homebanking.messaging.InvalidMessageException;
import com.homebanking.payments.application.port.in.PaymentReply;
import com.homebanking.payments.application.port.in.PaymentReplyUseCase;
import com.homebanking.payments.application.port.in.UnknownPaymentException;
import com.homebanking.payments.config.PaymentTopics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * {@code payments.replies}: only {@code AccountDebited} and {@code AccountDebitRejected} are expected; anything else
 * (a credit reply included) is an invalid message. A reply for an unknown sagaId is also an invalid message (straight
 * to {@code payments.replies-dlt}, no retries). Duplicate and late replies are ignored by the saga. Retries/DLT come
 * from libs/messaging (global settings).
 */
@Component
class PaymentRepliesListener {

    private final PaymentReplyUseCase useCase;

    PaymentRepliesListener(PaymentReplyUseCase useCase) {
        this.useCase = useCase;
    }

    @KafkaListener(id = "payments-replies", idIsGroup = false, topics = PaymentTopics.REPLIES)
    void onMessage(ConsumerRecord<String, Object> record) {
        String messageId = EnvelopeHeaders.read(record.headers(), EnvelopeHeaders.MESSAGE_ID);
        try {
            switch (record.value()) {
                case AccountDebited r -> useCase.onDebited(new PaymentReply(messageId, r.operationId(), r.sagaId(), null));
                case AccountDebitRejected r ->
                        useCase.onDebitRejected(new PaymentReply(messageId, r.operationId(), r.sagaId(), r.reason()));
                case null, default -> throw new InvalidMessageException(
                        "Unexpected message type on " + PaymentTopics.REPLIES);
            }
        } catch (UnknownPaymentException e) {
            throw new InvalidMessageException(e.getMessage(), e);
        }
    }
}
