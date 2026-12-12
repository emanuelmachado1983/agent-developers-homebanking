package com.homebanking.movements.adapter.in.messaging;

import com.homebanking.contracts.Topics;
import com.homebanking.contracts.v1.AccountOpened;
import com.homebanking.contracts.v1.LedgerEntryRecorded;
import com.homebanking.messaging.EnvelopeHeaders;
import com.homebanking.messaging.InvalidMessageException;
import com.homebanking.movements.application.port.in.ProjectionUseCase;
import com.homebanking.movements.domain.AccountView;
import com.homebanking.movements.domain.Currency;
import com.homebanking.movements.domain.EntryType;
import com.homebanking.movements.domain.InvalidMovementDataException;
import com.homebanking.movements.domain.Money;
import com.homebanking.movements.domain.Movement;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * {@code accounts.events}: {@code AccountOpened.v1} and {@code LedgerEntryRecorded.v1} feed the read model. Anything
 * invalid is an {@link InvalidMessageException} (straight to {@code accounts.events-dlt}, nothing stored). Retries and
 * DLT come from libs/messaging. On startup the main topic is replayed from the beginning (D-006-04).
 */
@Component
class AccountEventsListener extends ReplayFromBeginningListener {

    private final ProjectionUseCase projection;

    AccountEventsListener(ProjectionUseCase projection) {
        super(Topics.ACCOUNTS_EVENTS);
        this.projection = projection;
    }

    @KafkaListener(id = "movements-accounts-events", idIsGroup = false, topics = Topics.ACCOUNTS_EVENTS)
    void onMessage(ConsumerRecord<String, Object> record) {
        String messageId = EnvelopeHeaders.read(record.headers(), EnvelopeHeaders.MESSAGE_ID);
        try {
            switch (record.value()) {
                case AccountOpened event -> projection.accountOpened(messageId, toView(event));
                case LedgerEntryRecorded event -> projection.ledgerEntryRecorded(messageId, toMovement(event));
                case null, default -> throw new InvalidMessageException(
                        "Unexpected message type on " + Topics.ACCOUNTS_EVENTS);
            }
        } catch (InvalidMovementDataException e) {
            throw new InvalidMessageException(e.getMessage(), e);
        }
    }

    private static AccountView toView(AccountOpened event) {
        Currency currency = Currency.fromCode(event.currency())
                .orElseThrow(() -> new InvalidMovementDataException("Invalid AccountOpened: unknown currency"));
        return new AccountView(event.accountNumber(), event.ownerId(), event.type(), currency, event.openedAt());
    }

    private static Movement toMovement(LedgerEntryRecorded event) {
        Currency currency = Currency.fromCode(event.currency()).orElseThrow(
                () -> new InvalidMovementDataException("Invalid LedgerEntryRecorded: unknown currency"));
        EntryType entryType = EntryType.fromCode(event.entryType()).orElseThrow(
                () -> new InvalidMovementDataException("Invalid LedgerEntryRecorded: unknown entryType"));
        return new Movement(event.entryId(), event.accountNumber(), event.ownerId(), entryType,
                Money.of(event.amount(), currency), Money.of(event.balanceAfter(), currency),
                event.description(), event.reference(), event.recordedAt());
    }
}
