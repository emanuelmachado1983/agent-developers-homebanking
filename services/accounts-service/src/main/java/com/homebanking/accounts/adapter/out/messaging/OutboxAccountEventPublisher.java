package com.homebanking.accounts.adapter.out.messaging;

import com.homebanking.accounts.application.port.out.AccountEventPublisher;
import com.homebanking.accounts.domain.Account;
import com.homebanking.accounts.domain.LedgerEntry;
import com.homebanking.accounts.domain.OperationOutcome;
import com.homebanking.contracts.Topics;
import com.homebanking.contracts.v1.AccountCreditRejected;
import com.homebanking.contracts.v1.AccountCredited;
import com.homebanking.contracts.v1.AccountDebitRejected;
import com.homebanking.contracts.v1.AccountDebited;
import com.homebanking.contracts.v1.AccountOpened;
import com.homebanking.contracts.v1.LedgerEntryRecorded;
import com.homebanking.messaging.outbox.OutboxWriter;
import org.springframework.stereotype.Component;

/**
 * Maps domain changes to the v1 contract records and writes them to the outbox, inside the caller's transaction
 * (never sends to Kafka directly). Keys (docs/EVENTS.md): accountNumber on {@code accounts.events}, sagaId for replies.
 */
@Component
class OutboxAccountEventPublisher implements AccountEventPublisher {

    private final OutboxWriter outboxWriter;

    OutboxAccountEventPublisher(OutboxWriter outboxWriter) {
        this.outboxWriter = outboxWriter;
    }

    @Override
    public void accountOpened(Account account) {
        outboxWriter.write(Topics.ACCOUNTS_EVENTS, account.accountNumber(), new AccountOpened(
                account.accountNumber(), account.ownerId(), account.type().name(), account.currency().name(),
                account.openedAt()));
    }

    @Override
    public void ledgerEntryRecorded(Account account, LedgerEntry entry) {
        outboxWriter.write(Topics.ACCOUNTS_EVENTS, account.accountNumber(), new LedgerEntryRecorded(
                entry.id(), entry.accountNumber(), account.ownerId(), entry.entryType().name(),
                entry.amount().amount(), entry.amount().currency().name(), entry.balanceAfter().amount(),
                entry.description(), entry.reference(), entry.recordedAt()));
    }

    @Override
    public void reply(String replyTo, OperationOutcome outcome) {
        Object reply = switch (outcome.kind()) {
            case DEBITED -> new AccountDebited(outcome.operationId(), outcome.sagaId(), outcome.accountNumber(),
                    outcome.amount().amount(), outcome.balanceAfter().amount());
            case DEBIT_REJECTED -> new AccountDebitRejected(outcome.operationId(), outcome.sagaId(),
                    outcome.accountNumber(), outcome.reason().name());
            case CREDITED -> new AccountCredited(outcome.operationId(), outcome.sagaId(), outcome.accountNumber(),
                    outcome.amount().amount(), outcome.balanceAfter().amount());
            case CREDIT_REJECTED -> new AccountCreditRejected(outcome.operationId(), outcome.sagaId(),
                    outcome.accountNumber(), outcome.reason().name());
        };
        outboxWriter.write(replyTo, outcome.sagaId().toString(), reply);
    }
}
