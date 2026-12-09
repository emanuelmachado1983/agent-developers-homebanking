package com.homebanking.transfers.adapter.in.messaging;

import com.homebanking.contracts.Topics;
import com.homebanking.contracts.v1.AccountCreditRejected;
import com.homebanking.contracts.v1.AccountCredited;
import com.homebanking.contracts.v1.AccountDebitRejected;
import com.homebanking.contracts.v1.AccountDebited;
import com.homebanking.messaging.EnvelopeHeaders;
import com.homebanking.messaging.InvalidMessageException;
import com.homebanking.transfers.application.port.in.TransferReply;
import com.homebanking.transfers.application.port.in.TransferReplyUseCase;
import com.homebanking.transfers.application.port.in.UnknownTransferException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * {@code transfers.replies}: the four replies of accounts-service. A reply for an unknown sagaId is an invalid
 * message (straight to {@code transfers.replies-dlt}, no retries, D-004-03). Duplicate and late replies are ignored by
 * the saga. Retries/DLT come from libs/messaging (global settings).
 */
@Component
class TransferRepliesListener {

    private final TransferReplyUseCase useCase;

    TransferRepliesListener(TransferReplyUseCase useCase) {
        this.useCase = useCase;
    }

    @KafkaListener(id = "transfers-replies", idIsGroup = false, topics = Topics.TRANSFERS_REPLIES)
    void onMessage(ConsumerRecord<String, Object> record) {
        String messageId = EnvelopeHeaders.read(record.headers(), EnvelopeHeaders.MESSAGE_ID);
        try {
            switch (record.value()) {
                case AccountDebited r -> useCase.onDebited(reply(messageId, r.operationId(), r.sagaId(), null));
                case AccountDebitRejected r ->
                        useCase.onDebitRejected(reply(messageId, r.operationId(), r.sagaId(), r.reason()));
                case AccountCredited r -> useCase.onCredited(reply(messageId, r.operationId(), r.sagaId(), null));
                case AccountCreditRejected r ->
                        useCase.onCreditRejected(reply(messageId, r.operationId(), r.sagaId(), r.reason()));
                case null, default -> throw new InvalidMessageException(
                        "Unexpected message type on " + Topics.TRANSFERS_REPLIES);
            }
        } catch (UnknownTransferException e) {
            throw new InvalidMessageException(e.getMessage(), e);
        }
    }

    private static TransferReply reply(String messageId, UUID operationId, UUID sagaId,
                                       String reason) {
        return new TransferReply(messageId, operationId, sagaId, reason);
    }
}
