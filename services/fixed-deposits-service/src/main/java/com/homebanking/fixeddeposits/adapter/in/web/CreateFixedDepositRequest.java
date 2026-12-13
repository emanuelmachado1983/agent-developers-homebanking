package com.homebanking.fixeddeposits.adapter.in.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

/** POST body. {@code amount} must be a JSON string (a number is a 400); {@code termDays} a JSON integer. */
record CreateFixedDepositRequest(
        @JsonDeserialize(using = StrictStringDeserializer.class)
        @NotBlank(message = "must not be blank")
        @Size(max = 255, message = "size must be at most 255 characters")
        String accountNumber,
        @JsonDeserialize(using = StrictStringDeserializer.class)
        @ValidAmount
        String amount,
        @JsonDeserialize(using = StrictIntegerDeserializer.class)
        @NotNull(message = "must not be null")
        Integer termDays) {
}
