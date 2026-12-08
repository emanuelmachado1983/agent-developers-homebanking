package com.homebanking.accounts.adapter.in.web;

import com.homebanking.accounts.domain.LedgerEntry;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Deposit/withdrawal body. {@code amount} must be a JSON string (a number is a 400); its rules are checked by
 * {@link AmountParser}.
 */
record MoneyRequest(
        @JsonDeserialize(using = StrictStringDeserializer.class)
        String amount,
        @JsonDeserialize(using = StrictStringDeserializer.class)
        @Size(max = LedgerEntry.DESCRIPTION_MAX_LENGTH, message = "size must be at most 140 characters")
        String description) {
}
