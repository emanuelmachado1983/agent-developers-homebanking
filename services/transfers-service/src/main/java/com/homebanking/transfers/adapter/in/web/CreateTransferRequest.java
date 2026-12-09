package com.homebanking.transfers.adapter.in.web;

import com.homebanking.transfers.domain.Transfer;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * POST body. {@code amount} must be a JSON string (a number is a 400); {@code description} is optional (D-004-02).
 */
record CreateTransferRequest(
        @JsonDeserialize(using = StrictStringDeserializer.class)
        @NotBlank(message = "must not be blank")
        @Size(max = 255, message = "size must be at most 255 characters")
        String sourceAccountNumber,
        @JsonDeserialize(using = StrictStringDeserializer.class)
        @NotBlank(message = "must not be blank")
        @Size(max = 255, message = "size must be at most 255 characters")
        String destinationAccountNumber,
        @JsonDeserialize(using = StrictStringDeserializer.class)
        @ValidAmount
        String amount,
        @JsonDeserialize(using = StrictStringDeserializer.class)
        @Size(max = Transfer.DESCRIPTION_MAX_LENGTH, message = "size must be at most 140 characters")
        String description) {
}
