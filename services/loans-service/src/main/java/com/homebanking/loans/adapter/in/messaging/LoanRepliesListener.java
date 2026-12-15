package com.homebanking.loans.adapter.in.messaging;

import com.homebanking.contracts.v1.AccountCreditRejected;
import com.homebanking.contracts.v1.AccountCredited;
import com.homebanking.contracts.v1.AccountDebitRejected;
import com.homebanking.contracts.v1.AccountDebited;
import com.homebanking.loans.application.port.in.LoanReply;
import com.homebanking.loans.application.port.in.LoanReplyUseCase;
import com.homebanking.loans.application.port.in.UnknownLoanException;
import com.homebanking.loans.config.LoanTopics;
import com.homebanking.messaging.EnvelopeHeaders;
import com.homebanking.messaging.InvalidMessageException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * {@code loans.replies}: the four replies of accounts-service. A reply for an unknown sagaId is an invalid message
 * (straight to {@code loans.replies-dlt}, no retries). Duplicate and late replies are ignored by the saga.
 * Retries/DLT come from libs/messaging (global settings).
 */
@Component
class LoanRepliesListener {

    private final LoanReplyUseCase useCase;

    LoanRepliesListener(LoanReplyUseCase useCase) {
        this.useCase = useCase;
    }

    @KafkaListener(id = "loans-replies", idIsGroup = false, topics = LoanTopics.REPLIES)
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
                        "Unexpected message type on " + LoanTopics.REPLIES);
            }
        } catch (UnknownLoanException e) {
            throw new InvalidMessageException(e.getMessage(), e);
        }
    }

    private static LoanReply reply(String messageId, UUID operationId, UUID sagaId, String reason) {
        return new LoanReply(messageId, operationId, sagaId, reason);
    }
}
