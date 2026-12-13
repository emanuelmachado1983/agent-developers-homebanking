package com.homebanking.fixeddeposits.application.service;

import com.homebanking.fixeddeposits.application.port.in.CreateFixedDepositCommand;
import com.homebanking.fixeddeposits.application.port.in.CreateFixedDepositUseCase;
import com.homebanking.fixeddeposits.application.port.out.AccountReplicaPort;
import com.homebanking.fixeddeposits.application.port.out.FixedDepositMessagePublisher;
import com.homebanking.fixeddeposits.application.port.out.FixedDepositPort;
import com.homebanking.fixeddeposits.domain.AccountNotFoundException;
import com.homebanking.fixeddeposits.domain.AccountReplica;
import com.homebanking.fixeddeposits.domain.FixedDeposit;
import com.homebanking.fixeddeposits.domain.Money;
import com.homebanking.fixeddeposits.domain.RateTable;
import com.homebanking.fixeddeposits.domain.TimeoutPolicy;
import com.homebanking.messaging.correlation.CorrelationContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Starts the constitution saga. Validation order (SPEC-010): account in the replica and owned by the caller → term
 * offered → minimum → payout at most 1000000.00. Funds are not checked here: accounts-service decides. Nothing is
 * saved or published when a rule fails.
 */
@Service
public class CreateFixedDepositService implements CreateFixedDepositUseCase {

    private static final Logger log = LoggerFactory.getLogger(CreateFixedDepositService.class);

    private final AccountReplicaPort replicaPort;
    private final FixedDepositPort depositPort;
    private final FixedDepositMessagePublisher publisher;
    private final Clock clock;
    private final TimeoutPolicy timeoutPolicy;
    private final RateTable rateTable;

    public CreateFixedDepositService(AccountReplicaPort replicaPort, FixedDepositPort depositPort,
                                     FixedDepositMessagePublisher publisher, Clock clock,
                                     TimeoutPolicy timeoutPolicy, RateTable rateTable) {
        this.replicaPort = replicaPort;
        this.depositPort = depositPort;
        this.publisher = publisher;
        this.clock = clock;
        this.timeoutPolicy = timeoutPolicy;
        this.rateTable = rateTable;
    }

    @Override
    @Transactional
    public FixedDeposit create(CreateFixedDepositCommand command) {
        AccountReplica account = replicaPort.findByAccountNumber(command.accountNumber())
                .filter(a -> a.isOwnedBy(command.requestedBy()))
                .orElseThrow(AccountNotFoundException::new);
        Money principal = Money.requested(command.amount(), account.currency());
        RateTable.Quote quote = rateTable.quote(principal, command.termDays());

        FixedDeposit deposit = FixedDeposit.start(UUID.randomUUID(), command.requestedBy(), account.accountNumber(),
                principal, command.termDays(), quote, clock.instant(), timeoutPolicy,
                CorrelationContext.correlationId());
        FixedDeposit saved = depositPort.save(deposit);
        publisher.publish(saved.debitCommand());
        log.info("Fixed deposit created: fixedDepositId={}", saved.id());
        return saved;
    }
}
