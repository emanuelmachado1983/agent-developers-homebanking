package com.homebanking.accounts.application.port.in;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A deposit or withdrawal at a branch (REST). The amount must be a valid requested amount (> 0, at most 2 decimals,
 * at most 1000000.00); it is in the account's currency.
 */
public record CashOperationCommand(UUID ownerId, String accountNumber, BigDecimal amount, String description) {
}
