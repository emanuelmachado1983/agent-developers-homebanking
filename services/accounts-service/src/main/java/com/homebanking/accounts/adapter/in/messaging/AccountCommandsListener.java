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
import java.util.EnumSet;
import java.util.Set;

/**
 * {@code accounts.commands}: {@code DebitAccount.v1} and {@code CreditAccount.v1}.
 * <p>
 * Invalid messages throw {@link InvalidMessageException} (straight to {@code accounts.commands-dlt}, no reply, no
 * change): no {@code replyTo} or one that is not an allowed reply topic (D-003-04, {@link ReplyTopicsProperties}), an
 * amount that passes the D-15 format but not the business rules ({@code 0.00}, above {@code 1000000.00}) or an unknown
 * currency (D-003-02), an entry type the command does not accept (D-003-06 extended by SPEC-010, SPEC-012 and SPEC-014: debits only
 * {@code TRANSFER_OUT} / {@code FIXED_DEPOSIT_DEBIT} / {@code PAYMENT_DEBIT} / {@code LOAN_INSTALLMENT} / {@code CARD_PAYMENT} (SPEC-016), credits only
 * {@code TRANSFER_IN} / {@code TRANSFER_REVERSAL} / {@code FIXED_DEPOSIT_PAYOUT} / {@code LOAN_DISBURSEMENT}), a description longer than 140 characters (D-003-05), an
 * accountNumber longer than 255 characters (any shorter one that does not exist is an {@code ACCOUNT_NOT_FOUND}
 * reply), or an operationId already used by a movement of the other direction (D-003-05). Business rejections are
 * replies, sent by the use case.
 */
@Component
class AccountCommandsListener {

    /**
     * D-003-06 (extended by SPEC-010, SPEC-012 and SPEC-014): commands only record transfer, fixed deposit, payment
     * and loan entries.
     */
    private static final Set<EntryType> DEBIT_ENTRY_TYPES = EnumSet.of(EntryType.TRANSFER_OUT,
            EntryType.FIXED_DEPOSIT_DEBIT, EntryType.PAYMENT_DEBIT, EntryType.LOAN_INSTALLMENT,
            EntryType.CARD_PAYMENT);
    private static final Set<EntryType> CREDIT_ENTRY_TYPES = EnumSet.of(EntryType.TRANSFER_IN,
            EntryType.TRANSFER_REVERSAL, EntryType.FIXED_DEPOSIT_PAYOUT, EntryType.LOAN_DISBURSEMENT);

    private final DebitAccountUseCase debitAccountUseCase;
    private final CreditAccountUseCase creditAccountUseCase;
    private final Set<String> allowedReplyTopics;

    AccountCommandsListener(DebitAccountUseCase debitAccountUseCase, CreditAccountUseCase creditAccountUseCase,
                            ReplyTopicsProperties replyTopics) {
        this.debitAccountUseCase = debitAccountUseCase;
        this.creditAccountUseCase = creditAccountUseCase;
        this.allowedReplyTopics = replyTopics.allowed();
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

    private MoneyCommand toCommand(String messageId, String replyTo, DebitAccount command) {
        Currency currency = currency(command.currency());
        return new MoneyCommand(messageId, replyTo(replyTo), command.operationId(), command.sagaId(),
                accountNumber(command.accountNumber()), command.requestedBy(), amount(command.amount(), currency),
                entryType(command.entryType(), DEBIT_ENTRY_TYPES), description(command.description()));
    }

    private MoneyCommand toCommand(String messageId, String replyTo, CreditAccount command) {
        Currency currency = currency(command.currency());
        return new MoneyCommand(messageId, replyTo(replyTo), command.operationId(), command.sagaId(),
                accountNumber(command.accountNumber()), null, amount(command.amount(), currency),
                entryType(command.entryType(), CREDIT_ENTRY_TYPES), description(command.description()));
    }

    /** D-003-04: only an allowed reply topic (exact match); anything else is never written to. */
    private String replyTo(String replyTo) {
        if (replyTo == null || replyTo.isBlank()) {
            throw new InvalidMessageException("Command without replyTo header");
        }
        if (!allowedReplyTopics.contains(replyTo)) {
            throw new InvalidMessageException("replyTo header is not an allowed reply topic");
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

    /** D-003-05 / D-003-06: unknown, wrong-direction and non-transfer entry types are invalid messages. */
    private static EntryType entryType(String name, Set<EntryType> accepted) {
        EntryType type = EntryType.fromName(name)
                .orElseThrow(() -> new InvalidMessageException("Invalid command: unknown entryType"));
        if (!accepted.contains(type)) {
            throw new InvalidMessageException("Invalid command: entryType " + type + " not accepted, expected one of "
                    + accepted);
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
