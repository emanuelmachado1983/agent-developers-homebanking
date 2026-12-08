package com.homebanking.accounts.adapter.in.messaging;

import com.homebanking.accounts.application.port.in.OpenDefaultAccountUseCase;
import com.homebanking.contracts.Topics;
import com.homebanking.contracts.v1.UserRegistered;
import com.homebanking.messaging.EnvelopeHeaders;
import com.homebanking.messaging.InvalidMessageException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * {@code users.events}: {@code UserRegistered.v1} opens the user's default account. Never logs the event's personal
 * data (email, full name). Retries/DLT come from libs/messaging (global settings).
 */
@Component
class UserEventsListener {

    private final OpenDefaultAccountUseCase openDefaultAccountUseCase;

    UserEventsListener(OpenDefaultAccountUseCase openDefaultAccountUseCase) {
        this.openDefaultAccountUseCase = openDefaultAccountUseCase;
    }

    @KafkaListener(id = "accounts-users-events", idIsGroup = false, topics = Topics.USERS_EVENTS)
    void onMessage(ConsumerRecord<String, Object> record) {
        if (!(record.value() instanceof UserRegistered event)) {
            throw new InvalidMessageException("Unexpected message type on " + Topics.USERS_EVENTS);
        }
        openDefaultAccountUseCase.openDefaultAccount(
                EnvelopeHeaders.read(record.headers(), EnvelopeHeaders.MESSAGE_ID), event.userId());
    }
}
