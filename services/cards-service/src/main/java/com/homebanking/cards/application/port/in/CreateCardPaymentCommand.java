package com.homebanking.cards.application.port.in;

import java.math.BigDecimal;
import java.util.UUID;

/** Request to pay (part of) the last statement from an account. */
public record CreateCardPaymentCommand(UUID requestedBy, UUID cardId, String accountNumber, BigDecimal amount) {
}
