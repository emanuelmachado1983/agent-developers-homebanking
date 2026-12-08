package com.homebanking.accounts.application.service;

import com.homebanking.accounts.application.port.in.CreditAccountUseCase;
import com.homebanking.accounts.application.port.in.DebitAccountUseCase;
import com.homebanking.accounts.application.port.in.MoneyCommand;
import com.homebanking.accounts.application.port.in.OperationAlreadyUsedException;
import com.homebanking.accounts.application.port.out.AccountEventPublisher;
import com.homebanking.accounts.application.port.out.LedgerPort;
import com.homebanking.accounts.application.port.out.LoadAccountPort;
import com.homebanking.accounts.application.port.out.OperationLogPort;
import com.homebanking.accounts.application.port.out.ProcessedMessagePort;
import com.homebanking.accounts.application.port.out.SaveAccountPort;
import com.homebanking.accounts.domain.Account;
import com.homebanking.accounts.domain.CurrencyMismatchException;
import com.homebanking.accounts.domain.InsufficientFundsException;
import com.homebanking.accounts.domain.LedgerEntry;
import com.homebanking.accounts.domain.OperationOutcome;
import com.homebanking.accounts.domain.OperationOutcome.Direction;
import com.homebanking.accounts.domain.RejectionReason;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

/**
 * {@code DebitAccount.v1} / {@code CreditAccount.v1}, each in one transaction:
 * <ol>
 *     <li>messageId already processed → nothing at all (no reply);</li>
 *     <li>lock the account (pessimistic write) when it exists;</li>
 *     <li>operationId already applied → the stored reply is sent again, nothing else changes (checked after the lock,
 *     so two messages with the same operationId can never both apply it);</li>
 *     <li>rules in order: account exists → owner (debits with {@code requestedBy}) → currency → funds (debits);</li>
 *     <li>applied: balance, ledger entry ({@code reference} = sagaId), {@code LedgerEntryRecorded.v1}, stored outcome
 *     and the reply; rejected: stored outcome and the {@code ...Rejected} reply. Rejections are not exceptions.</li>
 * </ol>
 */
@Service
public class MoneyCommandService implements DebitAccountUseCase, CreditAccountUseCase {

    private static final Logger log = LoggerFactory.getLogger(MoneyCommandService.class);

    private final ProcessedMessagePort processedMessagePort;
    private final OperationLogPort operationLogPort;
    private final LoadAccountPort loadAccountPort;
    private final SaveAccountPort saveAccountPort;
    private final LedgerPort ledgerPort;
    private final AccountEventPublisher eventPublisher;
    private final Clock clock;

    public MoneyCommandService(ProcessedMessagePort processedMessagePort, OperationLogPort operationLogPort,
                               LoadAccountPort loadAccountPort, SaveAccountPort saveAccountPort,
                               LedgerPort ledgerPort, AccountEventPublisher eventPublisher, Clock clock) {
        this.processedMessagePort = processedMessagePort;
        this.operationLogPort = operationLogPort;
        this.loadAccountPort = loadAccountPort;
        this.saveAccountPort = saveAccountPort;
        this.ledgerPort = ledgerPort;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void debit(MoneyCommand command) {
        handle(command, Direction.DEBIT);
    }

    @Override
    @Transactional
    public void credit(MoneyCommand command) {
        handle(command, Direction.CREDIT);
    }

    private void handle(MoneyCommand command, Direction direction) {
        if (!processedMessagePort.markProcessed(command.messageId())) {
            log.info("{} command already processed (same messageId), skipped: operationId={}", direction,
                    command.operationId());
            return;
        }
        Optional<Account> locked = loadAccountPort.findByNumberForUpdate(command.accountNumber());

        Optional<OperationOutcome> previous = operationLogPort.find(command.operationId());
        if (previous.isPresent()) {
            OperationOutcome outcome = previous.get();
            if (outcome.kind().direction() != direction) {
                throw new OperationAlreadyUsedException();
            }
            log.info("{} operation already applied, resending the same reply: operationId={}, outcome={}",
                    direction, command.operationId(), outcome.kind());
            eventPublisher.reply(command.replyTo(), outcome);
            return;
        }

        OperationOutcome outcome = locked
                .map(account -> apply(account, command, direction))
                .orElseGet(() -> rejected(command, direction, RejectionReason.ACCOUNT_NOT_FOUND));
        operationLogPort.save(outcome);
        eventPublisher.reply(command.replyTo(), outcome);
        log.info("{} command: operationId={}, outcome={}{}", direction, command.operationId(), outcome.kind(),
                outcome.reason() == null ? "" : ", reason=" + outcome.reason());
    }

    private OperationOutcome apply(Account account, MoneyCommand command, Direction direction) {
        if (direction == Direction.DEBIT && command.requestedBy() != null
                && !account.isOwnedBy(command.requestedBy())) {
            return rejected(command, direction, RejectionReason.NOT_ACCOUNT_OWNER);
        }
        LedgerEntry entry;
        try {
            UUID entryId = UUID.randomUUID();
            String reference = command.sagaId().toString();
            entry = direction == Direction.DEBIT
                    ? account.debit(command.amount(), command.entryType(), command.description(), reference, entryId,
                    clock.instant().truncatedTo(ChronoUnit.MICROS))
                    : account.credit(command.amount(), command.entryType(), command.description(), reference, entryId,
                    clock.instant().truncatedTo(ChronoUnit.MICROS));
        } catch (CurrencyMismatchException e) {
            return rejected(command, direction, RejectionReason.CURRENCY_MISMATCH);
        } catch (InsufficientFundsException e) {
            return rejected(command, direction, RejectionReason.INSUFFICIENT_FUNDS);
        }
        saveAccountPort.updateBalance(account);
        ledgerPort.record(entry);
        eventPublisher.ledgerEntryRecorded(account, entry);
        return OperationOutcome.applied(command.operationId(), command.sagaId(), direction, entry);
    }

    private static OperationOutcome rejected(MoneyCommand command, Direction direction, RejectionReason reason) {
        return OperationOutcome.rejected(command.operationId(), command.sagaId(), command.accountNumber(), direction,
                reason);
    }
}
