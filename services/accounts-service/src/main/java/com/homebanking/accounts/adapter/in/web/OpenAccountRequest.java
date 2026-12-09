package com.homebanking.accounts.adapter.in.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

record OpenAccountRequest(
        @NotBlank(message = "must not be blank")
        @Pattern(regexp = "CAJA_AHORRO|CUENTA_CORRIENTE", message = "must be CAJA_AHORRO or CUENTA_CORRIENTE")
        String type,
        @NotBlank(message = "must not be blank")
        @Pattern(regexp = "ARS|USD", message = "must be ARS or USD")
        String currency) {
}
