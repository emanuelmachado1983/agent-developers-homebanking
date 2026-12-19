package com.homebanking.cards.adapter.in.messaging;

import com.homebanking.contracts.v1.AccountDebitRejected;
import com.homebanking.contracts.v1.AccountDebited;
import com.homebanking.messaging.EnvelopeHeaders;
import com.homebanking.messaging.InvalidMessageException;
import com.homebanking.cards.application.port.in.CardPaymentReply;
import com.homebanking.cards.application.port.in.CardPaymentReplyUseCase;
import com.homebanking.cards.application.port.in.UnknownCardPaymentException;
import com.homebanking.cards.config.CardTopics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * {@code cards.replies}: only {@code AccountDebited} and {@code AccountDebitRejected} are expected; anything else
 * (a credit reply included) is an invalid message. A reply for an unknown sagaId is also an invalid message (straight
 * to {@code cards.replies-dlt}, no retries). Duplicate and late replies are ignored by the saga. Retries/DLT come
 * from libs/messaging (global settings).
 */
@Component
class CardRepliesListener {

    private final CardPaymentReplyUseCase useCase;

    CardRepliesListener(CardPaymentReplyUseCase useCase) {
        this.useCase = useCase;
    }

    @KafkaListener(id = "cards-replies", idIsGroup = false, topics = CardTopics.REPLIES)
    void onMessage(ConsumerRecord<String, Object> record) {
        String messageId = EnvelopeHeaders.read(record.headers(), EnvelopeHeaders.MESSAGE_ID);
        try {
            switch (record.value()) {
                case AccountDebited r -> useCase.onDebited(new CardPaymentReply(messageId, r.operationId(), r.sagaId(), null));
                case AccountDebitRejected r ->
                        useCase.onDebitRejected(new CardPaymentReply(messageId, r.operationId(), r.sagaId(), r.reason()));
                case null, default -> throw new InvalidMessageException(
                        "Unexpected message type on " + CardTopics.REPLIES);
            }
        } catch (UnknownCardPaymentException e) {
            throw new InvalidMessageException(e.getMessage(), e);
        }
    }
}
