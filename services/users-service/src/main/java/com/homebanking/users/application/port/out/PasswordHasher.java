package com.homebanking.users.application.port.out;

/** Password hashing (BCrypt in the adapter). Hashes never leave the service. */
public interface PasswordHasher {

    String hash(String rawPassword);

    boolean matches(String rawPassword, String hash);

    /**
     * Runs a comparison against a dummy hash with the same cost, so a login with an unknown email takes roughly as
     * long as one with a wrong password. Always "fails".
     */
    void matchAgainstDummy(String rawPassword);
}
