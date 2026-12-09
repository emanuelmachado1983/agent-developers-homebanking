package com.homebanking.users.adapter.out.messaging;

import com.homebanking.contracts.Topics;
import com.homebanking.contracts.v1.UserRegistered;
import com.homebanking.messaging.outbox.OutboxWriter;
import com.homebanking.users.application.port.out.UserEventPublisher;
import com.homebanking.users.domain.User;
import org.springframework.stereotype.Component;

/** Writes user events to the outbox (same transaction as the business change). No DNI, no password hash. */
@Component
class OutboxUserEventPublisher implements UserEventPublisher {

    private final OutboxWriter outboxWriter;

    OutboxUserEventPublisher(OutboxWriter outboxWriter) {
        this.outboxWriter = outboxWriter;
    }

    @Override
    public void userRegistered(User user) {
        outboxWriter.write(Topics.USERS_EVENTS, user.id().toString(),
                new UserRegistered(user.id(), user.email(), user.fullName(), user.registeredAt()));
    }
}
