package com.homebanking.users.application.port.in;

import com.homebanking.users.domain.User;

/** POST /api/auth/register. */
public interface RegisterUserUseCase {

    /**
     * Registers a user and, in the same transaction, writes {@code UserRegistered.v1} to the outbox.
     *
     * @throws com.homebanking.users.domain.ValidationException      invalid fields (all of them listed)
     * @throws com.homebanking.users.domain.EmailAlreadyExistsException email already used (any letter case)
     * @throws com.homebanking.users.domain.DniAlreadyExistsException   DNI already used
     */
    User register(RegisterUserCommand command);
}
