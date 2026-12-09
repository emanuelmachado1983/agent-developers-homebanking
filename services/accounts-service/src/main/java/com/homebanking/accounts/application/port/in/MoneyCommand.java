package com.homebanking.accounts.application.port.in;

import com.homebanking.accounts.domain.EntryType;
import com.homebanking.accounts.domain.Money;

import java.util.Objects;
import java.util.UUID;

/**
 * A {@code DebitAccount.v1} / {@code CreditAccount.v1} command, already validated as a message (amount, currency,
 * entry type and description are valid; invalid ones never get here, they go to the DLT).
 *
 * @param messageId   the message's {@code messageId} (deduplication of redeliveries)
 * @param replyTo     topic where the reply is sent
 * @param requestedBy user that must own the account, or null when no ownership check applies (always null for credits)
 */
public record MoneyCommand(String messageId, String replyTo, UUID operationId, UUID sagaId, String accountNumber,
                           UUID requestedBy, Money amount, EntryType entryType, String description) {

    /**
     * Longest accountNumber a command may carry. A well-formed one has 10 digits; any other value that fits is simply
     * a missing account ({@code ACCOUNT_NOT_FOUND} reply), longer ones are invalid messages (they cannot be stored with
     * the outcome).
     */
    public static final int ACCOUNT_NUMBER_MAX_LENGTH = 255;

    public MoneyCommand {
        Objects.requireNonNull(messageId, "messageId must not be null");
        Objects.requireNonNull(replyTo, "replyTo must not be null");
        Objects.requireNonNull(operationId, "operationId must not be null");
        Objects.requireNonNull(sagaId, "sagaId must not be null");
        Objects.requireNonNull(accountNumber, "accountNumber must not be null");
        Objects.requireNonNull(amount, "amount must not be null");
        Objects.requireNonNull(entryType, "entryType must not be null");
    }
}
