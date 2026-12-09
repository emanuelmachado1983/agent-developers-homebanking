package com.homebanking.users.application.port.out;

import com.homebanking.users.domain.User;

/** Publishes user events through the outbox; must be called inside the business transaction. */
public interface UserEventPublisher {

    /** {@code UserRegistered.v1} on {@code users.events}, key = userId. */
    void userRegistered(User user);
}
