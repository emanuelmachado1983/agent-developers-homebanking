package com.homebanking.accounts.domain;

import java.util.Optional;

/** Supported currencies (docs/CONVENTIONS.md, Money). No operation mixes currencies. */
public enum Currency {
    ARS,
    USD;

    /** @return the currency with exactly that code, or empty for null/unknown codes (case sensitive) */
    public static Optional<Currency> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        for (Currency currency : values()) {
            if (currency.name().equals(code)) {
                return Optional.of(currency);
            }
        }
        return Optional.empty();
    }
}
