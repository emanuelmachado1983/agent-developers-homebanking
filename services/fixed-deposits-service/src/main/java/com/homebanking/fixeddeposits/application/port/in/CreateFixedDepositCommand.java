package com.homebanking.fixeddeposits.application.port.in;

import java.math.BigDecimal;
import java.util.UUID;

/** Request to create a fixed deposit. */
public record CreateFixedDepositCommand(UUID requestedBy, String accountNumber, BigDecimal amount, int termDays) {
}
