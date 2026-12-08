package com.homebanking.accounts.adapter.in.messaging;

import com.homebanking.accounts.application.port.in.CreditAccountUseCase;
import com.homebanking.accounts.application.port.in.DebitAccountUseCase;
import com.homebanking.accounts.application.port.in.MoneyCommand;
import com.homebanking.accounts.application.port.in.OperationAlreadyUsedException;
import com.homebanking.accounts.domain.Currency;
import com.homebanking.accounts.domain.EntryType;
import com.homebanking.accounts.domain.InvalidAmountException;
import com.homebanking.accounts.domain.InvalidEntryException;
import com.homebanking.accounts.domain.LedgerEntry;
import com.homebanking.accounts.domain.Money;
import com.homebanking.contracts.Topics;
import com.homebanking.contracts.v1.CreditAccount;
import com.homebanking.contracts.v1.DebitAccount;
import com.homebanking.messaging.EnvelopeHeaders;
import com.homebanking.messaging.InvalidMessageException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * {@code accounts.commands}: {@code DebitAccount.v1} and {@code CreditAccount.v1}.
 * <p>
 * Invalid messages throw {@link InvalidMessageException} (straight to {@code accounts.commands-dlt}, no reply, no
 * change): no or invalid {@code replyTo}, an amount that passes the D-15 format but not the business rules
 * ({@code 0.00}, above {@code 1000000.00}) or an unknown currency (D-003-02), an entry type that is unknown or not of
 * the command's direction, a description longer than 140 characters, an accountNumber longer than 255 characters
 * (any shorter one that does not exist is an {@code ACCOUNT_NOT_FOUND} reply), or an operationId already used by a movement of
 * the other direction. Business rejections are replies, sent by the use case.
 */
@Component
class AccountCommandsListener {

    /** A legal Kafka topic name. */
    private static final Pattern TOPIC_NAME = Pattern.compile("^[a-zA-Z0-9._-]{1,249}$");

    private final DebitAccountUseCase debitAccountUseCase;
    private final CreditAccountUseCase creditAccountUseCase;

    AccountCommandsListener(DebitAccountUseCase debitAccountUseCase, CreditAccountUseCase creditAccountUseCase) {
        this.debitAccountUseCase = debitAccountUseCase;
        this.creditAccountUseCase = creditAccountUseCase;
    }

    @KafkaListener(id = "accounts-commands", idIsGroup = false, topics = Topics.ACCOUNTS_COMMANDS)
    void onMessage(ConsumerRecord<String, Object> record) {
        String messageId = EnvelopeHeaders.read(record.headers(), EnvelopeHeaders.MESSAGE_ID);
        String replyTo = EnvelopeHeaders.read(record.headers(), EnvelopeHeaders.REPLY_TO);
        try {
            switch (record.value()) {
                case DebitAccount debit -> debitAccountUseCase.debit(toCommand(messageId, replyTo, debit));
                case CreditAccount credit -> creditAccountUseCase.credit(toCommand(messageId, replyTo, credit));
                case null, default -> throw new InvalidMessageException(
                        "Unexpected message type on " + Topics.ACCOUNTS_COMMANDS);
            }
        } catch (OperationAlreadyUsedException e) {
            throw new InvalidMessageException(e.getMessage(), e);
        }
    }

    private static MoneyCommand toCommand(String messageId, String replyTo, DebitAccount command) {
        Currency currency = currency(command.currency());
        return new MoneyCommand(messageId, replyTo(replyTo), command.operationId(), command.sagaId(),
                accountNumber(command.accountNumber()), command.requestedBy(), amount(command.amount(), currency),
                entryType(command.entryType(), false), description(command.description()));
    }

    private static MoneyCommand toCommand(String messageId, String replyTo, CreditAccount command) {
        Currency currency = currency(command.currency());
        return new MoneyCommand(messageId, replyTo(replyTo), command.operationId(), command.sagaId(),
                accountNumber(command.accountNumber()), null, amount(command.amount(), currency),
                entryType(command.entryType(), true), description(command.description()));
    }

    private static String replyTo(String replyTo) {
        if (replyTo == null || replyTo.isBlank()) {
            throw new InvalidMessageException("Command without replyTo header");
        }
        if (!TOPIC_NAME.matcher(replyTo).matches()) {
            throw new InvalidMessageException("replyTo header is not a valid topic name");
        }
        return replyTo;
    }

    /** Any value that fits is looked up (a missing account is a reply); a longer one cannot be stored: invalid. */
    private static String accountNumber(String accountNumber) {
        if (accountNumber.length() > MoneyCommand.ACCOUNT_NUMBER_MAX_LENGTH) {
            throw new InvalidMessageException("Invalid command: accountNumber too long");
        }
        return accountNumber;
    }

    /** D-003-02: an unknown currency is an invalid message, not a {@code CURRENCY_MISMATCH} reply. */
    private static Currency currency(String code) {
        return Currency.fromCode(code)
                .orElseThrow(() -> new InvalidMessageException("Invalid command: unknown currency"));
    }

    /** D-003-02: {@code 0.00} or above the maximum is an invalid message. */
    private static Money amount(BigDecimal amount, Currency currency) {
        try {
            return Money.requested(amount, currency);
        } catch (InvalidAmountException e) {
            throw new InvalidMessageException("Invalid command: amount " + e.getMessage());
        }
    }

    private static EntryType entryType(String name, boolean credit) {
        EntryType type = EntryType.fromName(name)
                .orElseThrow(() -> new InvalidMessageException("Invalid command: unknown entryType"));
        if (type.isCredit() != credit) {
            throw new InvalidMessageException(
                    "Invalid command: entryType must be a " + (credit ? "credit" : "debit") + " type");
        }
        return type;
    }

    private static String description(String description) {
        try {
            LedgerEntry.validateDescription(description);
            return description;
        } catch (InvalidEntryException e) {
            throw new InvalidMessageException("Invalid command: description " + e.getMessage());
        }
    }
}
