package com.homebanking.users.application.port.in;

/** Raw registration input; validated by the use case. {@link #toString()} hides the DNI and the password. */
public record RegisterUserCommand(String email, String fullName, String dni, String password) {

    @Override
    public String toString() {
        return "RegisterUserCommand[email=***, fullName=***, dni=***, password=***]";
    }
}
