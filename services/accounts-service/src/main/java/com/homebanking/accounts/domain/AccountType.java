package com.homebanking.accounts.domain;

import java.util.Optional;

public enum AccountType {
    CAJA_AHORRO,
    CUENTA_CORRIENTE;

    /** @return the type with exactly that name, or empty for null/unknown names (case sensitive) */
    public static Optional<AccountType> fromName(String name) {
        if (name == null) {
            return Optional.empty();
        }
        for (AccountType type : values()) {
            if (type.name().equals(name)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }
}
