package com.homebanking.transfers.application.service;

import com.homebanking.messaging.correlation.CorrelationContext;
import com.homebanking.transfers.application.port.in.StartTransferCommand;
import com.homebanking.transfers.application.port.in.StartTransferUseCase;
import com.homebanking.transfers.application.port.out.AccountReplicaPort;
import com.homebanking.transfers.application.port.out.TransferMessagePublisher;
import com.homebanking.transfers.application.port.out.TransferPort;
import com.homebanking.transfers.domain.AccountNotFoundException;
import com.homebanking.transfers.domain.AccountReplica;
import com.homebanking.transfers.domain.CurrencyMismatchException;
import com.homebanking.transfers.domain.DestinationNotFoundException;
import com.homebanking.transfers.domain.Money;
import com.homebanking.transfers.domain.SameAccountException;
import com.homebanking.transfers.domain.TimeoutPolicy;
import com.homebanking.transfers.domain.Transfer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Starts the saga. Validation order (SPEC-004): source in the replica and owned by the caller → destination in the
 * replica → not the same account → same currency. Funds are not checked here: accounts-service decides. Nothing is
 * saved or published when a rule fails.
 */
@Service
public class StartTransferService implements StartTransferUseCase {

    private static final Logger log = LoggerFactory.getLogger(StartTransferService.class);

    private final AccountReplicaPort replicaPort;
    private final TransferPort transferPort;
    private final TransferMessagePublisher publisher;
    private final Clock clock;
    private final TimeoutPolicy timeoutPolicy;

    public StartTransferService(AccountReplicaPort replicaPort, TransferPort transferPort,
                                TransferMessagePublisher publisher, Clock clock,
                                TimeoutPolicy timeoutPolicy) {
        this.replicaPort = replicaPort;
        this.transferPort = transferPort;
        this.publisher = publisher;
        this.clock = clock;
        this.timeoutPolicy = timeoutPolicy;
    }

    @Override
    @Transactional
    public Transfer start(StartTransferCommand command) {
        AccountReplica source = replicaPort.findByAccountNumber(command.sourceAccountNumber())
                .filter(account -> account.isOwnedBy(command.requestedBy()))
                .orElseThrow(AccountNotFoundException::new);
        AccountReplica destination = replicaPort.findByAccountNumber(command.destinationAccountNumber())
                .orElseThrow(DestinationNotFoundException::new);
        if (source.accountNumber().equals(destination.accountNumber())) {
            throw new SameAccountException();
        }
        if (source.currency() != destination.currency()) {
            throw new CurrencyMismatchException();
        }
        Money amount = Money.requested(command.amount(), source.currency());

        Transfer transfer = Transfer.start(UUID.randomUUID(), source.accountNumber(), destination.accountNumber(),
                command.requestedBy(), amount, command.description(), clock.instant(),
                timeoutPolicy, CorrelationContext.correlationId());
        Transfer saved = transferPort.save(transfer);
        publisher.publish(saved.debitCommand());
        log.info("Transfer started: transferId={}", saved.id());
        return saved;
    }
}
