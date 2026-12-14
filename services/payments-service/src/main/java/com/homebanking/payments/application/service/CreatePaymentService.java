package com.homebanking.payments.application.service;

import com.homebanking.messaging.correlation.CorrelationContext;
import com.homebanking.payments.application.port.in.CreatePaymentCommand;
import com.homebanking.payments.application.port.in.CreatePaymentUseCase;
import com.homebanking.payments.application.port.out.AccountReplicaPort;
import com.homebanking.payments.application.port.out.PaymentMessagePublisher;
import com.homebanking.payments.application.port.out.PaymentPort;
import com.homebanking.payments.domain.AccountNotFoundException;
import com.homebanking.payments.domain.AccountReplica;
import com.homebanking.payments.domain.Biller;
import com.homebanking.payments.domain.BillerCatalog;
import com.homebanking.payments.domain.BillerNotFoundException;
import com.homebanking.payments.domain.Money;
import com.homebanking.payments.domain.Payment;
import com.homebanking.payments.domain.TimeoutPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Starts the payment saga. Validation order (SPEC-012): account in the replica and owned by the caller → biller in
 * the catalog → currency = biller's → customer reference matches the biller's pattern. Funds are not checked here:
 * accounts-service decides. Nothing is saved or published when a rule fails.
 */
@Service
public class CreatePaymentService implements CreatePaymentUseCase {

    private static final Logger log = LoggerFactory.getLogger(CreatePaymentService.class);

    private final AccountReplicaPort replicaPort;
    private final PaymentPort paymentPort;
    private final PaymentMessagePublisher publisher;
    private final Clock clock;
    private final TimeoutPolicy timeoutPolicy;
    private final BillerCatalog catalog;

    public CreatePaymentService(AccountReplicaPort replicaPort, PaymentPort paymentPort,
                                PaymentMessagePublisher publisher, Clock clock, TimeoutPolicy timeoutPolicy,
                                BillerCatalog catalog) {
        this.replicaPort = replicaPort;
        this.paymentPort = paymentPort;
        this.publisher = publisher;
        this.clock = clock;
        this.timeoutPolicy = timeoutPolicy;
        this.catalog = catalog;
    }

    @Override
    @Transactional
    public Payment create(CreatePaymentCommand command) {
        AccountReplica account = replicaPort.findByAccountNumber(command.accountNumber())
                .filter(a -> a.isOwnedBy(command.requestedBy()))
                .orElseThrow(AccountNotFoundException::new);
        Biller biller = catalog.find(command.billerId()).orElseThrow(BillerNotFoundException::new);
        Money amount = Money.requested(command.amount(), account.currency());

        Payment payment = Payment.start(UUID.randomUUID(), command.requestedBy(), account, biller,
                command.customerReference(), amount, clock.instant(), timeoutPolicy,
                CorrelationContext.correlationId());
        Payment saved = paymentPort.save(payment);
        publisher.publish(saved.debitCommand());
        log.info("Payment created: paymentId={}", saved.id());
        return saved;
    }
}
