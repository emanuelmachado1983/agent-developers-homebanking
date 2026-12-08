package com.homebanking.users.domain;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Password rules (SPEC-001): 8–72 characters, at least one letter and one digit. BCrypt only uses the first 72
 * <em>bytes</em>, so a password longer than 72 bytes in UTF-8 is also rejected instead of being silently truncated.
 */
public final class PasswordPolicy {

    public static final String FIELD = "password";
    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 72;

    private PasswordPolicy() {
    }

    /** @return the violation, if the raw password breaks the policy */
    public static Optional<FieldViolation> check(String rawPassword) {
        if (rawPassword == null || rawPassword.isEmpty()) {
            return Optional.of(new FieldViolation(FIELD, "must not be blank"));
        }
        int length = rawPassword.codePointCount(0, rawPassword.length());
        if (length < MIN_LENGTH || exceedsMaxLength(rawPassword)) {
            return Optional.of(new FieldViolation(FIELD,
                    "must be between " + MIN_LENGTH + " and " + MAX_LENGTH + " characters (at most "
                            + MAX_LENGTH + " bytes)"));
        }
        boolean hasLetter = rawPassword.codePoints().anyMatch(Character::isLetter);
        boolean hasDigit = rawPassword.codePoints().anyMatch(Character::isDigit);
        if (!hasLetter || !hasDigit) {
            return Optional.of(new FieldViolation(FIELD, "must contain at least one letter and one digit"));
        }
        return Optional.empty();
    }

    /**
     * @return true if the password is over {@link #MAX_LENGTH} characters or over {@link #MAX_LENGTH} bytes in
     * UTF-8: it can never be a registered password and must not be handed to BCrypt (D-001-02)
     */
    public static boolean exceedsMaxLength(String rawPassword) {
        if (rawPassword == null) {
            return false;
        }
        return rawPassword.codePointCount(0, rawPassword.length()) > MAX_LENGTH
                || rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_LENGTH;
    }
}
