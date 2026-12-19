package com.homebanking.cards.domain;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** AC-016-07 / AC-016-09: the transitions of the card payment saga on the pure domain. */
class CardPaymentStateMachineTest {

    static final Instant NOW = Instant.parse("2026-12-10T10:00:00Z");
    TimeoutPolicy policy = new TimeoutPolicy(Duration.ofSeconds(10), 2, Duration.ofSeconds(30), 4);
    Card card;
    CardPayment payment;

    @BeforeEach
    void start() {
        card = Card.issue(UUID.randomUUID(), UUID.randomUUID(), "4321", CardPolicyTest.policy(), NOW);
        payment = CardPayment.start(UUID.randomUUID(), card, "0000000001", CardPolicyTest.ars("1150.00"), NOW, policy,
                "corr-1");
    }

    // AC-016-07
    @Test
    void start_isPending_withTheDebitCommand() {
        assertThat(payment.status()).isEqualTo(CardPaymentStatus.PENDING);
        assertThat(payment.stepAttempts()).isEqualTo(1);
        assertThat(payment.nextTimeoutAt()).isEqualTo(NOW.plusSeconds(10));
        CardPaymentAction.SendDebit command = payment.debitCommand();
        assertThat(command.operationId()).isEqualTo(
                UUID.nameUUIDFromBytes((payment.id() + ":debit").getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertThat(command.sagaId()).isEqualTo(payment.id());
        assertThat(command.entryType()).isEqualTo(EntryType.CARD_PAYMENT);
        assertThat(command.description()).isEqualTo("Card payment •••• 4321");
        assertThat(command.amount().amount()).isEqualByComparingTo("1150.00");
        assertThat(command.requestedBy()).isEqualTo(card.ownerId());
    }

    // AC-016-07
    @Test
    void debited_completesAndStopsTheTimeout() {
        payment.onDebited(CardPayment.debitOperationId(payment.id()), NOW.plusSeconds(3));

        assertThat(payment.status()).isEqualTo(CardPaymentStatus.COMPLETED);
        assertThat(payment.completedAt()).isEqualTo(NOW.plusSeconds(3));
        assertThat(payment.nextTimeoutAt()).isNull();
        assertThat(payment.failureReason()).isNull();
    }

    // AC-016-07
    @Test
    void debitRejected_failsWithReason() {
        payment.onDebitRejected(CardPayment.debitOperationId(payment.id()), "INSUFFICIENT_FUNDS", NOW.plusSeconds(3));

        assertThat(payment.status()).isEqualTo(CardPaymentStatus.FAILED);
        assertThat(payment.failureReason()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(payment.completedAt()).isNull();
        assertThat(payment.nextTimeoutAt()).isNull();
    }

    // AC-016-09: final states never change
    @Test
    void finalStates_rejectEveryFurtherReply() {
        UUID op = CardPayment.debitOperationId(payment.id());
        payment.onDebited(op, NOW);

        assertThatThrownBy(() -> payment.onDebited(op, NOW.plusSeconds(1))).isInstanceOf(InvalidTransitionException.class);
        assertThatThrownBy(() -> payment.onDebitRejected(op, "X", NOW.plusSeconds(1)))
                .isInstanceOf(InvalidTransitionException.class);
        assertThat(payment.status()).isEqualTo(CardPaymentStatus.COMPLETED);
    }

    // AC-016-09: a reply of another operation is not accepted
    @Test
    void replyWithAnotherOperationId_isRejected() {
        assertThatThrownBy(() -> payment.onDebited(UUID.randomUUID(), NOW))
                .isInstanceOf(InvalidTransitionException.class);
        assertThat(payment.status()).isEqualTo(CardPaymentStatus.PENDING);
    }

    // AC-016-09: SPEC-008 timeouts: 10s, 20s, 30s (cap) ... then REQUIRES_ATTENTION
    @Test
    void timeouts_resendWithBackoff_thenGiveUp() {
        assertThat(payment.onTimeout(NOW.plusSeconds(9), policy)).isEmpty();

        Optional<CardPaymentAction> second = payment.onTimeout(NOW.plusSeconds(10), policy);
        assertThat(second).containsInstanceOf(CardPaymentAction.SendDebit.class);
        assertThat(payment.stepAttempts()).isEqualTo(2);
        assertThat(payment.nextTimeoutAt()).isEqualTo(NOW.plusSeconds(30)); // +20 s
        assertThat(payment.onTimeout(NOW.plusSeconds(29), policy)).isEmpty();

        assertThat(payment.onTimeout(NOW.plusSeconds(30), policy)).isPresent();
        assertThat(payment.nextTimeoutAt()).isEqualTo(NOW.plusSeconds(60)); // +30 s (cap)
        assertThat(payment.onTimeout(NOW.plusSeconds(60), policy)).isPresent();
        assertThat(payment.stepAttempts()).isEqualTo(4);
        assertThat(payment.status()).isEqualTo(CardPaymentStatus.PENDING);

        Optional<CardPaymentAction> gaveUp = payment.onTimeout(NOW.plusSeconds(90), policy);
        assertThat(gaveUp).containsInstanceOf(CardPaymentAction.GaveUp.class);
        assertThat(payment.status()).isEqualTo(CardPaymentStatus.REQUIRES_ATTENTION);
        assertThat(payment.attentionReason()).isEqualTo(AttentionReason.DEBIT_TIMEOUT);
        assertThat(payment.nextTimeoutAt()).isNull();
        assertThat(payment.onTimeout(NOW.plusSeconds(500), policy)).isEmpty();
    }

    // AC-016-09: a reply after REQUIRES_ATTENTION changes nothing
    @Test
    void repliesAfterRequiresAttention_areRejectedAndChangeNothing() {
        for (int i = 1; i <= 4; i++) {
            payment.onTimeout(NOW.plusSeconds(100L * i), policy);
        }
        assertThat(payment.status()).isEqualTo(CardPaymentStatus.REQUIRES_ATTENTION);

        assertThatThrownBy(() -> payment.onDebited(CardPayment.debitOperationId(payment.id()), NOW.plusSeconds(1000)))
                .isInstanceOf(InvalidTransitionException.class);
        assertThat(payment.status()).isEqualTo(CardPaymentStatus.REQUIRES_ATTENTION);
        assertThat(payment.completedAt()).isNull();
    }

    // AC-016-09: the timeout is a no-op on final payments
    @Test
    void timeout_ignoresFinalPayments() {
        payment.onDebitRejected(CardPayment.debitOperationId(payment.id()), "INSUFFICIENT_FUNDS", NOW);

        assertThat(payment.onTimeout(NOW.plusSeconds(1000), policy)).isEmpty();
        assertThat(payment.status()).isEqualTo(CardPaymentStatus.FAILED);
    }
}
