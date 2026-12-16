package com.homebanking.cards.application.service;

import com.homebanking.cards.application.port.in.CreateCardPaymentCommand;
import com.homebanking.cards.application.port.in.CreateCardPaymentUseCase;
import com.homebanking.cards.application.port.out.AccountReplicaPort;
import com.homebanking.cards.application.port.out.CardMessagePublisher;
import com.homebanking.cards.application.port.out.CardPaymentPort;
import com.homebanking.cards.application.port.out.CardPort;
import com.homebanking.cards.domain.AccountNotFoundException;
import com.homebanking.cards.domain.AccountReplica;
import com.homebanking.cards.domain.Card;
import com.homebanking.cards.domain.CardNotFoundException;
import com.homebanking.cards.domain.CardPayment;
import com.homebanking.cards.domain.Currency;
import com.homebanking.cards.domain.CurrencyNotSupportedException;
import com.homebanking.cards.domain.Money;
import com.homebanking.cards.domain.NothingToPayException;
import com.homebanking.cards.domain.PaymentExceedsBalanceException;
import com.homebanking.cards.domain.PaymentInProgressException;
import com.homebanking.cards.domain.Statement;
import com.homebanking.cards.domain.TimeoutPolicy;
import com.homebanking.messaging.correlation.CorrelationContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Starts the card payment saga. Validation order (SPEC-016): amount, card owned, account in the replica and owned, ARS
 * account, no PENDING payment, something outstanding, amount within the outstanding. The last three run under the
 * card's lock. Funds are not checked here: accounts-service decides. Nothing is saved or published when a rule fails.
 */
@Service
public class CreateCardPaymentService implements CreateCardPaymentUseCase {

    private static final Logger log = LoggerFactory.getLogger(CreateCardPaymentService.class);

    private final CardPort cardPort;
    private final CardPaymentPort paymentPort;
    private final AccountReplicaPort replicaPort;
    private final CardMessagePublisher publisher;
    private final CardStateReader stateReader;
    private final Clock clock;
    private final TimeoutPolicy timeoutPolicy;

    public CreateCardPaymentService(CardPort cardPort, CardPaymentPort paymentPort, AccountReplicaPort replicaPort,
                                    CardMessagePublisher publisher, CardStateReader stateReader, Clock clock,
                                    TimeoutPolicy timeoutPolicy) {
        this.cardPort = cardPort;
        this.paymentPort = paymentPort;
        this.replicaPort = replicaPort;
        this.publisher = publisher;
        this.stateReader = stateReader;
        this.clock = clock;
        this.timeoutPolicy = timeoutPolicy;
    }

    @Override
    @Transactional
    public CardPayment create(CreateCardPaymentCommand command) {
        Money amount = Money.requested(command.amount(), Currency.ARS);
        // Lock first: the card is read once, fresh, under its write lock. Ownership is checked on that copy.
        Card card = cardPort.findByIdForUpdate(command.cardId())
                .filter(c -> c.ownerId().equals(command.requestedBy()))
                .orElseThrow(CardNotFoundException::new);
        AccountReplica account = replicaPort.findByAccountNumber(command.accountNumber())
                .filter(a -> a.isOwnedBy(command.requestedBy()))
                .orElseThrow(AccountNotFoundException::new);
        if (account.currency() != Currency.ARS) {
            throw new CurrencyNotSupportedException();
        }

        if (paymentPort.existsPending(card.id())) {
            throw new PaymentInProgressException();
        }
        Statement last = stateReader.lastStatement(card).orElseThrow(NothingToPayException::new);
        Money outstanding = stateReader.outstanding(last);
        if (outstanding.isZero()) {
            throw new NothingToPayException();
        }
        if (amount.isGreaterThan(outstanding)) {
            throw new PaymentExceedsBalanceException();
        }

        CardPayment payment = CardPayment.start(UUID.randomUUID(), card, account.accountNumber(), amount,
                clock.instant(), timeoutPolicy, CorrelationContext.correlationId());
        CardPayment saved = paymentPort.save(payment);
        try (JobCorrelation ignored = new JobCorrelation(saved)) { // causationId = the payment id (SPEC-016)
            publisher.publish(saved.debitCommand());
        }
        log.info("Card payment created: cardId={} paymentId={}", card.id(), saved.id());
        return saved;
    }
}
