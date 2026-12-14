package com.homebanking.payments.adapter.in.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

/** POST body. Every field must be a JSON string; in particular {@code amount} (a number is a 400). */
record CreatePaymentRequest(
        @JsonDeserialize(using = StrictStringDeserializer.class)
        @NotBlank(message = "must not be blank")
        @Size(max = 255, message = "size must be at most 255 characters")
        String accountNumber,
        @JsonDeserialize(using = StrictStringDeserializer.class)
        @NotBlank(message = "must not be blank")
        @Size(max = 255, message = "size must be at most 255 characters")
        String billerId,
        @JsonDeserialize(using = StrictStringDeserializer.class)
        @TrimmedSize(min = 1, max = 30, message = "must have between 1 and 30 characters")
        String customerReference,
        @JsonDeserialize(using = StrictStringDeserializer.class)
        @ValidAmount
        String amount) {
}
