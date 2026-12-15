package com.homebanking.loans.adapter.in.web;

import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * A requested amount (D-003-07): a JSON/query string with a plain decimal number, {@code > 0}, at most 2 decimals
 * (never rounded; {@code "10"}, {@code "10.5"} and {@code "10.50"} are accepted). The limits of the loan offer
 * (minimum, maximum) are business rules (422) checked by the use case, not format rules.
 */
final class AmountParser {

    static final String FIELD = "amount";
    private static final Pattern NUMBER = Pattern.compile("^-?[0-9]{1,20}(\\.[0-9]{1,20})?$");

    private AmountParser() {
    }

    static BigDecimal parse(String text) {
        if (text == null || text.isBlank()) {
            throw new RequestValidationException(FIELD, "must not be blank");
        }
        if (!NUMBER.matcher(text).matches()) {
            throw new RequestValidationException(FIELD, "must be a decimal number such as \"100.50\"");
        }
        BigDecimal amount = new BigDecimal(text);
        if (amount.scale() > 2) {
            throw new RequestValidationException(FIELD, "must have at most 2 decimals");
        }
        if (amount.signum() <= 0) {
            throw new RequestValidationException(FIELD, "must be greater than 0");
        }
        return amount.setScale(2, java.math.RoundingMode.HALF_EVEN);
    }
}
