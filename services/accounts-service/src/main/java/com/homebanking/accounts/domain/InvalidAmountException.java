package com.homebanking.accounts.domain;

/**
 * An amount that is not valid money (null, negative, more than 2 decimals) or not a valid requested amount
 * (not &gt; 0, above the maximum). The message is a short rule description, safe to show to a client
 * (e.g. "must be greater than 0"); it never contains the value.
 */
public class InvalidAmountException extends RuntimeException {

    public InvalidAmountException(String rule) {
        super(rule);
    }
}
