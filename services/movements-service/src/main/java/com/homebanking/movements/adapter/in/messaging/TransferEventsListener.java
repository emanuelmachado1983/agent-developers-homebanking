package com.homebanking.movements.adapter.in.messaging;

import com.homebanking.contracts.Topics;
import com.homebanking.contracts.v1.TransferCompleted;
import com.homebanking.contracts.v1.TransferFailed;
import com.homebanking.messaging.EnvelopeHeaders;
import com.homebanking.messaging.InvalidMessageException;
import com.homebanking.movements.application.port.in.ProjectionUseCase;
import com.homebanking.movements.domain.Currency;
import com.homebanking.movements.domain.InvalidMovementDataException;
import com.homebanking.movements.domain.TransferOutcome;
import com.homebanking.movements.domain.TransferStatus;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * {@code transfers.events}: how each transfer ended. The failure reason of {@code TransferFailed.v1} is dropped on
 * purpose (D-004-10). On startup the main topic is replayed from the beginning (D-006-04).
 */
@Component
class TransferEventsListener extends ReplayFromBeginningListener {

    private final ProjectionUseCase projection;

    TransferEventsListener(ProjectionUseCase projection) {
        super(Topics.TRANSFERS_EVENTS);
        this.projection = projection;
    }

    @KafkaListener(id = "movements-transfers-events", idIsGroup = false, topics = Topics.TRANSFERS_EVENTS)
    void onMessage(ConsumerRecord<String, Object> record) {
        String messageId = EnvelopeHeaders.read(record.headers(), EnvelopeHeaders.MESSAGE_ID);
        try {
            switch (record.value()) {
                case TransferCompleted event -> {
                    requireKnownCurrency(event.currency());
                    projection.transferFinished(messageId, new TransferOutcome(event.transferId(),
                            event.sourceAccountNumber(), event.destinationAccountNumber(), TransferStatus.COMPLETED,
                            false, event.completedAt()));
                }
                case TransferFailed event -> {
                    requireKnownCurrency(event.currency());
                    projection.transferFinished(messageId, new TransferOutcome(event.transferId(),
                            event.sourceAccountNumber(), event.destinationAccountNumber(), TransferStatus.FAILED,
                            event.compensated(), event.failedAt()));
                }
                case null, default -> throw new InvalidMessageException(
                        "Unexpected message type on " + Topics.TRANSFERS_EVENTS);
            }
        } catch (InvalidMovementDataException e) {
            throw new InvalidMessageException(e.getMessage(), e);
        }
    }

    private static void requireKnownCurrency(String code) {
        if (Currency.fromCode(code).isEmpty()) {
            throw new InvalidMovementDataException("Invalid transfer event: unknown currency");
        }
    }
}
