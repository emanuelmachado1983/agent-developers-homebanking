package com.homebanking.payments.application.port.in;

import java.math.BigDecimal;
import java.util.UUID;

/** Request to pay a bill. {@code customerReference} is as typed (the use case trims it). */
public record CreatePaymentCommand(UUID requestedBy, String accountNumber, String billerId, String customerReference,
                                   BigDecimal amount) {
}
