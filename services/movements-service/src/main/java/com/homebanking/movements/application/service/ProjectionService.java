package com.homebanking.movements.application.service;

import com.homebanking.movements.application.port.in.ProjectionUseCase;
import com.homebanking.movements.application.port.out.AccountViewPort;
import com.homebanking.movements.application.port.out.MovementPort;
import com.homebanking.movements.application.port.out.ProcessedMessagePort;
import com.homebanking.movements.application.port.out.TransferOutcomePort;
import com.homebanking.movements.domain.AccountView;
import com.homebanking.movements.domain.Movement;
import com.homebanking.movements.domain.TransferOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Stores the events as received; the streams are joined at query time, so arrival order does not matter. */
@Service
public class ProjectionService implements ProjectionUseCase {

    private static final Logger log = LoggerFactory.getLogger(ProjectionService.class);

    private final ProcessedMessagePort processedMessagePort;
    private final MovementPort movementPort;
    private final AccountViewPort accountViewPort;
    private final TransferOutcomePort transferOutcomePort;

    public ProjectionService(ProcessedMessagePort processedMessagePort, MovementPort movementPort,
                             AccountViewPort accountViewPort, TransferOutcomePort transferOutcomePort) {
        this.processedMessagePort = processedMessagePort;
        this.movementPort = movementPort;
        this.accountViewPort = accountViewPort;
        this.transferOutcomePort = transferOutcomePort;
    }

    @Override
    @Transactional
    public void accountOpened(String messageId, AccountView account) {
        if (!processedMessagePort.markProcessed(messageId)) {
            log.info("AccountOpened already processed (same messageId), skipped");
            return;
        }
        if (!accountViewPort.saveIfAbsent(account)) {
            log.debug("AccountOpened for an account already known (different messageId), skipped");
        }
    }

    @Override
    @Transactional
    public void ledgerEntryRecorded(String messageId, Movement movement) {
        if (!processedMessagePort.markProcessed(messageId)) {
            log.info("LedgerEntryRecorded already processed (same messageId), skipped");
            return;
        }
        if (!movementPort.saveIfAbsent(movement)) {
            log.debug("LedgerEntryRecorded for an entry already known (different messageId), skipped");
        }
    }

    @Override
    @Transactional
    public void transferFinished(String messageId, TransferOutcome outcome) {
        if (!processedMessagePort.markProcessed(messageId)) {
            log.info("Transfer outcome already processed (same messageId), skipped");
            return;
        }
        transferOutcomePort.findById(outcome.transferId()).ifPresentOrElse(existing -> {
            if (existing.status() == outcome.status()) {
                log.debug("Outcome of transfer {} already known (different messageId), skipped",
                        outcome.transferId());
            } else {
                log.warn("Contradicting outcome for transfer {}: already {}, received {}; keeping the first",
                        outcome.transferId(), existing.status(), outcome.status());
            }
        }, () -> transferOutcomePort.save(outcome));
    }
}
