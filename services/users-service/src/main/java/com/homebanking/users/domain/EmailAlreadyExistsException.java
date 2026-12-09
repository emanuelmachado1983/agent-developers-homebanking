package com.homebanking.users.domain;

/** The (lowercased) email is already registered. The message never contains the email. */
public class EmailAlreadyExistsException extends RuntimeException {

    public EmailAlreadyExistsException() {
        super("Email is already registered");
    }
}
