package com.homebanking.loans.application.port.in;

import java.math.BigDecimal;
import java.util.UUID;

/** Request to take a loan. */
public record CreateLoanCommand(UUID requestedBy, String accountNumber, BigDecimal amount, int termMonths) {
}
