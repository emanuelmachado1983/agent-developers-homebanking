package com.homebanking.users.application.port.in;

import com.homebanking.users.domain.AccessToken;

/** POST /api/auth/login. */
public interface LoginUseCase {

    /**
     * @throws com.homebanking.users.domain.ValidationException          email or password missing
     * @throws com.homebanking.users.domain.InvalidCredentialsException unknown email or wrong password (identical)
     */
    AccessToken login(LoginCommand command);
}
