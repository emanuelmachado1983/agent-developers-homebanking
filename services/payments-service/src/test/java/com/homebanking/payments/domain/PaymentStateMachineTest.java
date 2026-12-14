package com.homebanking.payments.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentStateMachineTest {

    private static final Instant NOW = Instant.parse("2026-12-13T10:00:00Z");
    private static final TimeoutPolicy POLICY =
            new TimeoutPolicy(Duration.ofSeconds(10), 2, Duration.ofSeconds(30), 3);
    private static final UUID OWNER = UUID.randomUUID();
    private static final Biller BILLER =
            new Biller("northern-electric", "Northern Electric", BillerCategory.ELECTRICITY, Currency.ARS, "\\d{8,12}");
    private static final AccountReplica ACCOUNT = new AccountReplica("0000000001", OWNER, Currency.ARS);

    private static Payment start(String reference) {
        return Payment.start(UUID.randomUUID(), OWNER, ACCOUNT, BILLER, reference,
                Money.requested(new BigDecimal("15000.00"), Currency.ARS), NOW, POLICY, "corr-1");
    }

    // AC-012-01
    @Test
    void start_isPendingWithTrimmedReference_attemptOne_andDeterministicDebitCommand() {
        Payment p = start("  00123456 ");

        assertThat(p.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(p.customerReference()).isEqualTo("00123456");
        assertThat(p.billerName()).isEqualTo("Northern Electric");
        assertThat(p.stepAttempts()).isEqualTo(1);
        assertThat(p.nextTimeoutAt()).isEqualTo(NOW.plusSeconds(10));
        PaymentAction.SendDebit command = p.debitCommand();
        assertThat(command.operationId()).isEqualTo(Payment.debitOperationId(p.id()));
        assertThat(command).isEqualTo(p.debitCommand());
        assertThat(command.description()).isEqualTo("Northern Electric 00123456");
        assertThat(command.entryType()).isEqualTo(EntryType.PAYMENT_DEBIT);
        assertThat(command.requestedBy()).isEqualTo(OWNER);
    }

    // AC-012-02
    @Test
    void start_withLongestNameAndReference_descriptionFitsTheLedgerLimit() {
        Biller long60 = new Biller("long-name", "n".repeat(60), BillerCategory.WATER, Currency.ARS, "\\d+");
        Payment p = Payment.start(UUID.randomUUID(), OWNER, ACCOUNT, long60, "1".repeat(30),
                Money.requested(BigDecimal.TEN, Currency.ARS), NOW, POLICY, null);

        assertThat(p.description()).hasSize(91);
    }

    // AC-012-02
    @Test
    void start_rejectsEmptyOrTooLongReferenceAndCurrencyMismatch() {
        Biller any = new Biller("any-biller", "Any", BillerCategory.GAS, Currency.ARS, ".*");
        Money ten = Money.requested(BigDecimal.TEN, Currency.ARS);
        assertThatThrownBy(() -> Payment.start(UUID.randomUUID(), OWNER, ACCOUNT, any, "  ", ten, NOW, POLICY, null))
                .isInstanceOf(InvalidCustomerReferenceException.class);
        assertThatThrownBy(() -> Payment.start(UUID.randomUUID(), OWNER, ACCOUNT, any, "1".repeat(31), ten, NOW,
                POLICY, null)).isInstanceOf(InvalidCustomerReferenceException.class);
        assertThatThrownBy(() -> Payment.start(UUID.randomUUID(), OWNER,
                new AccountReplica("0000000002", OWNER, Currency.USD), any, "1", ten, NOW, POLICY, null))
                .isInstanceOf(CurrencyMismatchException.class);
    }

    // AC-012-03
    @Test
    void onDebited_completes_andAnyOtherReplyIsRejectedWithoutChange() {
        Payment p = start("00123456");
        UUID op = Payment.debitOperationId(p.id());

        assertThatThrownBy(() -> p.onDebited(UUID.randomUUID(), NOW)).isInstanceOf(InvalidTransitionException.class);
        assertThat(p.status()).isEqualTo(PaymentStatus.PENDING);
        p.onDebited(op, NOW.plusSeconds(1));

        assertThat(p.status()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(p.completedAt()).isEqualTo(NOW.plusSeconds(1));
        assertThat(p.nextTimeoutAt()).isNull();
        assertThatThrownBy(() -> p.onDebited(op, NOW)).isInstanceOf(InvalidTransitionException.class);
        assertThatThrownBy(() -> p.onDebitRejected(op, "X", NOW)).isInstanceOf(InvalidTransitionException.class);
    }

    // AC-012-04
    @Test
    void onDebitRejected_failsWithReason() {
        Payment p = start("00123456");

        p.onDebitRejected(Payment.debitOperationId(p.id()), "INSUFFICIENT_FUNDS", NOW);

        assertThat(p.status()).isEqualTo(PaymentStatus.FAILED);
        assertThat(p.failureReason()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(p.completedAt()).isNull();
        assertThat(p.onTimeout(NOW.plusSeconds(999), POLICY)).isEmpty();
    }

    // AC-012-05: timeout(n) uses the attempt count after the increment
    @Test
    void onTimeout_resendsSameCommandWithBackoff_thenGivesUp() {
        Payment p = start("00123456");
        PaymentAction.SendDebit first = p.debitCommand();

        assertThat(p.onTimeout(NOW.plusSeconds(9), POLICY)).isEmpty();
        assertThat(p.onTimeout(NOW.plusSeconds(10), POLICY)).contains(first);
        assertThat(p.stepAttempts()).isEqualTo(2);
        assertThat(p.nextTimeoutAt()).isEqualTo(NOW.plusSeconds(10 + 20));
        assertThat(p.onTimeout(NOW.plusSeconds(30), POLICY)).contains(first);
        assertThat(p.stepAttempts()).isEqualTo(3);
        assertThat(p.nextTimeoutAt()).isEqualTo(NOW.plusSeconds(30 + 30));

        var gaveUp = p.onTimeout(NOW.plusSeconds(60), POLICY);

        assertThat(gaveUp).get().isInstanceOf(PaymentAction.GaveUp.class);
        assertThat(p.status()).isEqualTo(PaymentStatus.REQUIRES_ATTENTION);
        assertThat(p.attentionReason()).isEqualTo(AttentionReason.DEBIT_TIMEOUT);
        assertThat(p.nextTimeoutAt()).isNull();
        assertThatThrownBy(() -> p.onDebited(Payment.debitOperationId(p.id()), NOW))
                .isInstanceOf(InvalidTransitionException.class);
    }
}
