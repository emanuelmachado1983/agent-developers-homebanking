package com.homebanking.cards.application.port.in;

import java.math.BigDecimal;
import java.util.UUID;

/** A simulated purchase. {@code installments} is the number the user chose (checked against the offered ones). */
public record MakePurchaseCommand(UUID requestedBy, UUID cardId, String merchantId, BigDecimal amount,
                                  int installments) {
}
