package com.homebanking.users.domain;

/** The DNI is already registered. The message never contains the DNI. */
public class DniAlreadyExistsException extends RuntimeException {

    public DniAlreadyExistsException() {
        super("DNI is already registered");
    }
}
