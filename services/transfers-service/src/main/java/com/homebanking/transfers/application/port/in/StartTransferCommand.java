package com.homebanking.transfers.application.port.in;

import java.math.BigDecimal;
import java.util.UUID;

/** Request to start a transfer. {@code description} may be null. */
public record StartTransferCommand(UUID requestedBy, String sourceAccountNumber, String destinationAccountNumber,
                                   BigDecimal amount, String description) {
}
