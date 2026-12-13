package com.homebanking.fixeddeposits.adapter.in.messaging;

import com.homebanking.contracts.Topics;
import com.homebanking.contracts.v1.AccountOpened;
import com.homebanking.contracts.v1.LedgerEntryRecorded;
import com.homebanking.fixeddeposits.application.port.in.RegisterAccountUseCase;
import com.homebanking.fixeddeposits.domain.AccountReplica;
import com.homebanking.fixeddeposits.domain.Currency;
import com.homebanking.messaging.EnvelopeHeaders;
import com.homebanking.messaging.InvalidMessageException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * {@code accounts.events}: {@code AccountOpened.v1} fills the accounts replica. {@code LedgerEntryRecorded.v1}
 * (whatever its entryType) is not needed by this service and is skipped.
 */
@Component
class AccountEventsListener {

    private final RegisterAccountUseCase registerAccountUseCase;

    AccountEventsListener(RegisterAccountUseCase registerAccountUseCase) {
        this.registerAccountUseCase = registerAccountUseCase;
    }

    @KafkaListener(id = "fixed-deposits-accounts-events", idIsGroup = false, topics = Topics.ACCOUNTS_EVENTS)
    void onMessage(ConsumerRecord<String, Object> record) {
        switch (record.value()) {
            case AccountOpened event -> {
                Currency currency = Currency.fromCode(event.currency())
                        .orElseThrow(() -> new InvalidMessageException("Invalid AccountOpened: unknown currency"));
                registerAccountUseCase.register(
                        EnvelopeHeaders.read(record.headers(), EnvelopeHeaders.MESSAGE_ID),
                        new AccountReplica(event.accountNumber(), event.ownerId(), currency));
            }
            case LedgerEntryRecorded ignored -> {
                // not used by fixed-deposits-service
            }
            case null, default -> throw new InvalidMessageException(
                    "Unexpected message type on " + Topics.ACCOUNTS_EVENTS);
        }
    }
}
