package com.homebanking.users.application.port.in;

/** Login input. {@link #toString()} hides the password. */
public record LoginCommand(String email, String password) {

    @Override
    public String toString() {
        return "LoginCommand[email=***, password=***]";
    }
}
