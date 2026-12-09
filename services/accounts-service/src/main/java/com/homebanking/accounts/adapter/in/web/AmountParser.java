package com.homebanking.accounts.adapter.in.web;

import com.homebanking.accounts.domain.Currency;
import com.homebanking.accounts.domain.InvalidAmountException;
import com.homebanking.accounts.domain.Money;

import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * A requested amount (docs/CONVENTIONS.md): present, a plain decimal number, {@code > 0}, at most 2 decimals (more
 * is rejected, never rounded), {@code <= 1000000.00}.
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
        try {
            // The rules do not depend on the currency; the real one is applied again by the use case.
            Money.requested(amount, Currency.ARS);
        } catch (InvalidAmountException e) {
            throw new RequestValidationException(FIELD, e.getMessage());
        }
        return amount;
    }
}
