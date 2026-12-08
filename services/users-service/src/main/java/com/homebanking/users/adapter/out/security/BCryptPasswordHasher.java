package com.homebanking.users.adapter.out.security;

import com.homebanking.users.application.port.out.PasswordHasher;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * BCrypt (spring-security-crypto, default cost). BCrypt only uses 72 bytes and the encoder throws on longer input.
 * The use cases never pass such a password; as a last line of defence it simply never matches here (never a 500).
 */
@Component
class BCryptPasswordHasher implements PasswordHasher {

    private static final int MAX_BCRYPT_BYTES = 72;

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    /** Same cost as real hashes, so the dummy comparison takes as long as a real one. */
    private final String dummyHash = encoder.encode(UUID.randomUUID().toString());

    @Override
    public String hash(String rawPassword) {
        return encoder.encode(rawPassword);
    }

    @Override
    public boolean matches(String rawPassword, String hash) {
        if (tooLongForBcrypt(rawPassword)) {
            encoder.matches("", dummyHash);
            return false;
        }
        return encoder.matches(rawPassword, hash);
    }

    @Override
    public void matchAgainstDummy(String rawPassword) {
        encoder.matches(tooLongForBcrypt(rawPassword) ? "" : rawPassword, dummyHash);
    }

    private static boolean tooLongForBcrypt(String rawPassword) {
        return rawPassword != null && rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_BYTES;
    }
}
