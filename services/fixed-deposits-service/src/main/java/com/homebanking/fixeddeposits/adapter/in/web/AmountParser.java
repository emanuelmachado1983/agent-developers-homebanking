package com.homebanking.fixeddeposits.adapter.in.web;

import com.homebanking.fixeddeposits.domain.Currency;
import com.homebanking.fixeddeposits.domain.InvalidAmountException;
import com.homebanking.fixeddeposits.domain.Money;

import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * A requested amount (D-004-01): a JSON string with a plain decimal number, {@code > 0}, at most 2 decimals (never
 * rounded; {@code "10"}, {@code "10.5"} and {@code "10.50"} are accepted), {@code <= 1000000.00}.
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
        if (amount.scale() > Money.SCALE) {
            throw new RequestValidationException(FIELD, "must have at most " + Money.SCALE + " decimals");
        }
        try {
            // The rules do not depend on the currency; the use case applies them again with the real one.
            Money.requested(amount, Currency.ARS);
        } catch (InvalidAmountException e) {
            throw new RequestValidationException(FIELD, e.getMessage());
        }
        return amount.setScale(Money.SCALE, Money.ROUNDING);
    }
}
