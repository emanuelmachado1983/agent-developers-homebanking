package com.homebanking.users.application.port.in;

import com.homebanking.users.domain.User;

import java.util.UUID;

/** GET /api/users/me. */
public interface GetUserUseCase {

    /** @throws com.homebanking.users.domain.UserNotFoundException if no user has this id */
    User getById(UUID userId);
}
