package com.homebanking.fixeddeposits.adapter.in.messaging;

import com.homebanking.contracts.v1.AccountCreditRejected;
import com.homebanking.contracts.v1.AccountCredited;
import com.homebanking.contracts.v1.AccountDebitRejected;
import com.homebanking.contracts.v1.AccountDebited;
import com.homebanking.fixeddeposits.application.port.in.FixedDepositReply;
import com.homebanking.fixeddeposits.application.port.in.FixedDepositReplyUseCase;
import com.homebanking.fixeddeposits.application.port.in.UnknownFixedDepositException;
import com.homebanking.fixeddeposits.config.FixedDepositTopics;
import com.homebanking.messaging.EnvelopeHeaders;
import com.homebanking.messaging.InvalidMessageException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * {@code fixed-deposits.replies}: the four replies of accounts-service. A reply for an unknown sagaId is an invalid
 * message (straight to {@code fixed-deposits.replies-dlt}, no retries). Duplicate and late replies are ignored by the
 * saga. Retries/DLT come from libs/messaging (global settings).
 */
@Component
class FixedDepositRepliesListener {

    private final FixedDepositReplyUseCase useCase;

    FixedDepositRepliesListener(FixedDepositReplyUseCase useCase) {
        this.useCase = useCase;
    }

    @KafkaListener(id = "fixed-deposits-replies", idIsGroup = false, topics = FixedDepositTopics.REPLIES)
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
                        "Unexpected message type on " + FixedDepositTopics.REPLIES);
            }
        } catch (UnknownFixedDepositException e) {
            throw new InvalidMessageException(e.getMessage(), e);
        }
    }

    private static FixedDepositReply reply(String messageId, UUID operationId, UUID sagaId, String reason) {
        return new FixedDepositReply(messageId, operationId, sagaId, reason);
    }
}
