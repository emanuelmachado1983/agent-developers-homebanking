package com.homebanking.users.domain;

/** Wrong password or unknown email: deliberately indistinguishable. */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException() {
        super("Invalid email or password");
    }
}
