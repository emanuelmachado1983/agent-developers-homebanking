package com.homebanking.loans.application.service;

import com.homebanking.loans.application.port.in.CreateLoanCommand;
import com.homebanking.loans.application.port.in.CreateLoanUseCase;
import com.homebanking.loans.application.port.out.AccountReplicaPort;
import com.homebanking.loans.application.port.out.LoanMessagePublisher;
import com.homebanking.loans.application.port.out.LoanPort;
import com.homebanking.loans.domain.AccountNotFoundException;
import com.homebanking.loans.domain.AccountReplica;
import com.homebanking.loans.domain.ActiveLoanExistsException;
import com.homebanking.loans.domain.AmortizationSchedule;
import com.homebanking.loans.domain.Currency;
import com.homebanking.loans.domain.CurrencyNotSupportedException;
import com.homebanking.loans.domain.Loan;
import com.homebanking.loans.domain.LoanOffer;
import com.homebanking.loans.domain.Money;
import com.homebanking.loans.domain.TimeoutPolicy;
import com.homebanking.messaging.correlation.CorrelationContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.UUID;

/**
 * Starts the disbursement saga. Validation order (SPEC-014): account in the replica and owned by the caller → ARS
 * account → term offered → amount within the limits → no other active loan. Funds are not an issue here (the money is
 * credited). Nothing is saved or published when a rule fails.
 */
@Service
public class CreateLoanService implements CreateLoanUseCase {

    private static final Logger log = LoggerFactory.getLogger(CreateLoanService.class);

    private final AccountReplicaPort replicaPort;
    private final LoanPort loanPort;
    private final LoanMessagePublisher publisher;
    private final Clock clock;
    private final TimeoutPolicy timeoutPolicy;
    private final LoanOffer offer;

    public CreateLoanService(AccountReplicaPort replicaPort, LoanPort loanPort, LoanMessagePublisher publisher,
                             Clock clock, TimeoutPolicy timeoutPolicy, LoanOffer offer) {
        this.replicaPort = replicaPort;
        this.loanPort = loanPort;
        this.publisher = publisher;
        this.clock = clock;
        this.timeoutPolicy = timeoutPolicy;
        this.offer = offer;
    }

    @Override
    @Transactional
    public Loan create(CreateLoanCommand command) {
        AccountReplica account = replicaPort.findByAccountNumber(command.accountNumber())
                .filter(a -> a.isOwnedBy(command.requestedBy()))
                .orElseThrow(AccountNotFoundException::new);
        if (account.currency() != Currency.ARS) {
            throw new CurrencyNotSupportedException();
        }
        Money principal = Money.of(command.amount(), Currency.ARS);
        BigDecimal annualRate = offer.check(principal, command.termMonths());
        // Fast path for the common case; the unique "active loan per owner" column of the database decides under
        // concurrency (LoanPort#save).
        if (loanPort.existsActiveByOwner(command.requestedBy())) {
            throw new ActiveLoanExistsException();
        }
        AmortizationSchedule schedule = AmortizationSchedule.compute(principal, annualRate, command.termMonths());
        Loan loan = Loan.start(UUID.randomUUID(), command.requestedBy(), account.accountNumber(), principal,
                command.termMonths(), annualRate, schedule, clock.instant(), timeoutPolicy,
                CorrelationContext.correlationId());
        Loan saved = loanPort.save(loan);
        publisher.publish(saved.disbursementCommand());
        log.info("Loan created: loanId={}", saved.id());
        return saved;
    }
}
