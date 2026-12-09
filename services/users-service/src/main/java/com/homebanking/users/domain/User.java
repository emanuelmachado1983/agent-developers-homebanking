package com.homebanking.users.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A registered user. Validates its own invariants: email (valid, max 254, stored lowercase), full name (trimmed,
 * 2–100 chars) and DNI (7–8 digits). The password hash is opaque here; hashing is the {@code PasswordHasher} port.
 * {@link #toString()} never shows the DNI or the password hash.
 */
public final class User {

    public static final int EMAIL_MAX_LENGTH = 254;
    public static final int FULL_NAME_MIN_LENGTH = 2;
    public static final int FULL_NAME_MAX_LENGTH = 100;

    private static final Pattern EMAIL = Pattern.compile(
            "^[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+(\\.[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+)*"
                    + "@[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+$");
    private static final Pattern DNI = Pattern.compile("^\\d{7,8}$");

    private final UUID id;
    private final String email;
    private final String fullName;
    private final String dni;
    private final String passwordHash;
    private final Instant registeredAt;

    private User(UUID id, String email, String fullName, String dni, String passwordHash, Instant registeredAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.passwordHash = requireText(passwordHash, "passwordHash");
        this.registeredAt = Objects.requireNonNull(registeredAt, "registeredAt");
        List<FieldViolation> violations = validate(email, fullName, dni);
        if (!violations.isEmpty()) {
            throw new ValidationException(violations);
        }
        this.email = normalizeEmail(email);
        this.fullName = normalizeFullName(fullName);
        this.dni = dni;
    }

    /** A new user; email is lowercased and the full name trimmed. */
    public static User register(UUID id, String email, String fullName, String dni, String passwordHash,
                                Instant registeredAt) {
        return new User(id, email, fullName, dni, passwordHash, registeredAt);
    }

    /** Rebuilds a stored user (same invariants). */
    public static User restore(UUID id, String email, String fullName, String dni, String passwordHash,
                               Instant registeredAt) {
        return new User(id, email, fullName, dni, passwordHash, registeredAt);
    }

    /** Every failing field among email, fullName and dni (empty if all valid). Never echoes the values. */
    public static List<FieldViolation> validate(String email, String fullName, String dni) {
        List<FieldViolation> violations = new ArrayList<>();
        if (email == null || email.isBlank()) {
            violations.add(new FieldViolation("email", "must not be blank"));
        } else {
            String normalized = normalizeEmail(email);
            if (normalized.length() > EMAIL_MAX_LENGTH) {
                violations.add(new FieldViolation("email", "must be at most " + EMAIL_MAX_LENGTH + " characters"));
            } else if (!EMAIL.matcher(normalized).matches()) {
                violations.add(new FieldViolation("email", "must be a valid email address"));
            }
        }
        if (fullName == null || fullName.isBlank()) {
            violations.add(new FieldViolation("fullName", "must not be blank"));
        } else {
            String trimmed = normalizeFullName(fullName);
            int length = trimmed.codePointCount(0, trimmed.length());
            if (length < FULL_NAME_MIN_LENGTH || length > FULL_NAME_MAX_LENGTH) {
                violations.add(new FieldViolation("fullName", "must be between " + FULL_NAME_MIN_LENGTH + " and "
                        + FULL_NAME_MAX_LENGTH + " characters"));
            }
        }
        if (dni == null || dni.isBlank()) {
            violations.add(new FieldViolation("dni", "must not be blank"));
        } else if (!DNI.matcher(dni).matches()) {
            violations.add(new FieldViolation("dni", "must be 7 or 8 digits"));
        }
        return violations;
    }

    /** Emails are compared, stored and looked up trimmed and lowercased. */
    public static String normalizeEmail(String email) {
        return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }

    public static String normalizeFullName(String fullName) {
        return fullName == null ? null : fullName.strip();
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    public UUID id() {
        return id;
    }

    public String email() {
        return email;
    }

    public String fullName() {
        return fullName;
    }

    public String dni() {
        return dni;
    }

    public String passwordHash() {
        return passwordHash;
    }

    public Instant registeredAt() {
        return registeredAt;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof User other && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "User[id=" + id + "]";
    }
}
