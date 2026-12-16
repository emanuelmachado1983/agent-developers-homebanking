package com.homebanking.cards.domain;

import java.util.regex.Pattern;

/** A fictional merchant of the configured catalog (D-016-02). The name is a proper noun, never translated. */
public record Merchant(String id, String name, MerchantCategory category) {

    private static final Pattern ID = Pattern.compile("[a-z0-9-]{3,40}");
    public static final int MAX_NAME_LENGTH = 60;

    public Merchant {
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("cards configuration: merchant id must match [a-z0-9-]{3,40}");
        }
        if (name == null || name.isBlank() || name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("cards configuration: merchant " + id
                    + ": name must have 1 to 60 characters");
        }
        if (category == null) {
            throw new IllegalArgumentException("cards configuration: merchant " + id + ": category is required");
        }
    }
}
