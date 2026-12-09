package com.homebanking.users.domain;

/** No user with the requested id. */
public class UserNotFoundException extends RuntimeException {

    public UserNotFoundException() {
        super("User not found");
    }
}
