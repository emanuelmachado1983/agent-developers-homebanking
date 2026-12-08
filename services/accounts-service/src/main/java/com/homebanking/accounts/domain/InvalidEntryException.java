package com.homebanking.accounts.domain;

/**
 * A ledger entry that breaks a structural rule (entry type not valid for the movement, description too long, ...).
 * The message is a short rule description; it never contains the rejected value.
 */
public class InvalidEntryException extends RuntimeException {

    private final String field;

    public InvalidEntryException(String field, String rule) {
        super(rule);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
