package com.homebanking.users.adapter.out.security;

import com.homebanking.users.application.port.out.PasswordHasher;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** BCrypt (spring-security-crypto, default cost). */
@Component
class BCryptPasswordHasher implements PasswordHasher {

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    /** Same cost as real hashes, so the dummy comparison takes as long as a real one. */
    private final String dummyHash = encoder.encode(UUID.randomUUID().toString());

    @Override
    public String hash(String rawPassword) {
        return encoder.encode(rawPassword);
    }

    @Override
    public boolean matches(String rawPassword, String hash) {
        return encoder.matches(rawPassword, hash);
    }

    @Override
    public void matchAgainstDummy(String rawPassword) {
        encoder.matches(rawPassword, dummyHash);
    }
}
