package com.homebanking.fixeddeposits.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Every transition of the diagram of docs/EVENTS.md ("Fixed deposit sagas") and the ones that must be refused. */
class FixedDepositStateMachineTest {

    static final Instant T0 = Instant.parse("2026-12-13T10:00:00Z");
    static final DayLength DAY = new DayLength(Duration.ofHours(1));
    static final TimeoutPolicy POLICY = new TimeoutPolicy(Duration.ofSeconds(10), 2, Duration.ofSeconds(30), 4);

    FixedDeposit pending() {
        Money principal = Money.of(new java.math.BigDecimal("100000.00"), Currency.ARS);
        RateTable.Quote quote = RateTableTest.table().quote(principal, 30);
        return FixedDeposit.start(UUID.randomUUID(), UUID.randomUUID(), "0000000001", principal, 30, quote, T0, POLICY,
                "corr-1");
    }

    UUID debitOp(FixedDeposit d) {
        return UUID.nameUUIDFromBytes((d.id() + ":debit").getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    UUID payoutOp(FixedDeposit d) {
        return UUID.nameUUIDFromBytes((d.id() + ":payout").getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    FixedDeposit active() {
        FixedDeposit d = pending();
        d.onDebited(debitOp(d), T0.plusSeconds(1), DAY);
        return d;
    }

    FixedDeposit maturing() {
        FixedDeposit d = active();
        assertThat(d.onMaturity(d.maturesAt(), POLICY)).isPresent();
        return d;
    }

    // AC-010-01
    @Test
    void start_isPendingWithFrozenRateInterestAndDeterministicDebitCommand() {
        FixedDeposit d = pending();

        assertThat(d.status()).isEqualTo(FixedDepositStatus.PENDING);
        assertThat(d.annualRate()).isEqualByComparingTo("29.00");
        assertThat(d.interest().amount().toPlainString()).isEqualTo("2383.56");
        assertThat(d.payoutAmount().amount().toPlainString()).isEqualTo("102383.56");
        assertThat(d.stepAttempts()).isEqualTo(1);
        assertThat(d.nextTimeoutAt()).isEqualTo(T0.plusSeconds(10));
        var debit = (FixedDepositAction.SendDebit) d.debitCommand();
        assertThat(debit.operationId()).isEqualTo(debitOp(d));
        assertThat(debit.entryType()).isEqualTo(EntryType.FIXED_DEPOSIT_DEBIT);
        assertThat(debit.requestedBy()).isEqualTo(d.ownerId());
        assertThat(debit.amount()).isEqualTo(d.principal());
        assertThat(debit.description()).isNull();
    }

    // AC-010-03
    @Test
    void onDebited_movesToActiveWithMaturityAndNoTimeout() {
        FixedDeposit d = pending();

        d.onDebited(debitOp(d), T0.plusSeconds(5), DAY);

        assertThat(d.status()).isEqualTo(FixedDepositStatus.ACTIVE);
        assertThat(d.constitutedAt()).isEqualTo(T0.plusSeconds(5));
        assertThat(d.maturesAt()).isEqualTo(T0.plusSeconds(5).plus(Duration.ofHours(30)));
        assertThat(d.nextTimeoutAt()).isNull();
    }

    // AC-010-04
    @Test
    void onDebitRejected_movesToFailedWithReason() {
        FixedDeposit d = pending();

        d.onDebitRejected(debitOp(d), "INSUFFICIENT_FUNDS", T0.plusSeconds(1));

        assertThat(d.status()).isEqualTo(FixedDepositStatus.FAILED);
        assertThat(d.failureReason()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(d.nextTimeoutAt()).isNull();
        assertThat(d.onMaturity(T0.plus(Duration.ofDays(999)), POLICY)).isEmpty();
        assertThat(d.onTimeout(T0.plus(Duration.ofDays(999)), POLICY)).isEmpty();
    }

    // AC-010-05
    @Test
    void onMaturity_beforeMaturesAtDoesNothing_atMaturesAtMovesToMaturingWithOnePayoutCommand() {
        FixedDeposit d = active();

        assertThat(d.onMaturity(d.maturesAt().minusMillis(1), POLICY)).isEmpty();
        assertThat(d.status()).isEqualTo(FixedDepositStatus.ACTIVE);

        Optional<FixedDepositAction> action = d.onMaturity(d.maturesAt(), POLICY);

        assertThat(d.status()).isEqualTo(FixedDepositStatus.MATURING);
        assertThat(d.stepAttempts()).isEqualTo(1);
        assertThat(d.nextTimeoutAt()).isEqualTo(d.maturesAt().plusSeconds(10));
        var credit = (FixedDepositAction.SendCredit) action.orElseThrow();
        assertThat(credit.operationId()).isEqualTo(payoutOp(d));
        assertThat(credit.amount().amount().toPlainString()).isEqualTo("102383.56");
        assertThat(credit.entryType()).isEqualTo(EntryType.FIXED_DEPOSIT_PAYOUT);
        assertThat(credit.accountNumber()).isEqualTo("0000000001");
        // a second run on the same deposit sends nothing
        assertThat(d.onMaturity(d.maturesAt().plusSeconds(1), POLICY)).isEmpty();
    }

    // AC-010-05
    @Test
    void onCredited_movesToPaidWithPaidAt() {
        FixedDeposit d = maturing();

        d.onCredited(payoutOp(d), T0.plus(Duration.ofDays(2)));

        assertThat(d.status()).isEqualTo(FixedDepositStatus.PAID);
        assertThat(d.paidAt()).isEqualTo(T0.plus(Duration.ofDays(2)));
        assertThat(d.nextTimeoutAt()).isNull();
    }

    // AC-010-07
    @Test
    void onCreditRejected_movesToRequiresAttentionPayoutRejected() {
        FixedDeposit d = maturing();

        d.onCreditRejected(payoutOp(d), "ACCOUNT_NOT_FOUND", T0.plus(Duration.ofDays(2)));

        assertThat(d.status()).isEqualTo(FixedDepositStatus.REQUIRES_ATTENTION);
        assertThat(d.attentionReason()).isEqualTo(AttentionReason.PAYOUT_REJECTED);
        assertThat(d.nextTimeoutAt()).isNull();
        assertThat(d.paidAt()).isNull();
    }

    // AC-010-08: timeout(n) = min(first x multiplier^(n-1), max) and the sequence of re-sends
    @Test
    void timeoutPolicy_isExponentialWithCap() {
        assertThat(POLICY.timeout(1)).isEqualTo(Duration.ofSeconds(10));
        assertThat(POLICY.timeout(2)).isEqualTo(Duration.ofSeconds(20));
        assertThat(POLICY.timeout(3)).isEqualTo(Duration.ofSeconds(30));
        assertThat(POLICY.timeout(4)).isEqualTo(Duration.ofSeconds(30));
        TimeoutPolicy defaults = TimeoutPolicy.defaults();
        assertThat(defaults.timeout(1)).isEqualTo(Duration.ofSeconds(30));
        assertThat(defaults.timeout(2)).isEqualTo(Duration.ofSeconds(60));
        assertThat(defaults.timeout(4)).isEqualTo(Duration.ofSeconds(240));
        assertThat(defaults.timeout(5)).isEqualTo(Duration.ofMinutes(5));
        assertThat(defaults.maxAttempts()).isEqualTo(4);
    }

    // AC-010-08
    @Test
    void onTimeout_inPending_resendsTheSameDebitThenGivesUpWithDebitTimeout() {
        FixedDeposit d = pending();
        Instant now = T0;

        assertThat(d.onTimeout(now.plusMillis(9_999), POLICY)).isEmpty();
        for (int attempt = 2; attempt <= 4; attempt++) {
            now = d.nextTimeoutAt();
            FixedDepositAction action = d.onTimeout(now, POLICY).orElseThrow();
            assertThat(action).isEqualTo(d.debitCommand());
            assertThat(d.stepAttempts()).isEqualTo(attempt);
            assertThat(d.nextTimeoutAt()).isEqualTo(now.plus(POLICY.timeout(attempt)));
            assertThat(d.status()).isEqualTo(FixedDepositStatus.PENDING);
        }
        now = d.nextTimeoutAt();
        FixedDepositAction last = d.onTimeout(now, POLICY).orElseThrow();

        assertThat(last).isInstanceOf(FixedDepositAction.GaveUp.class);
        assertThat(d.status()).isEqualTo(FixedDepositStatus.REQUIRES_ATTENTION);
        assertThat(d.attentionReason()).isEqualTo(AttentionReason.DEBIT_TIMEOUT);
    }

    // AC-010-08
    @Test
    void onTimeout_inMaturing_resendsTheSamePayoutThenGivesUpWithPayoutTimeout() {
        FixedDeposit d = maturing();
        FixedDepositAction first = null;
        for (int attempt = 2; attempt <= 4; attempt++) {
            Instant now = d.nextTimeoutAt();
            FixedDepositAction action = d.onTimeout(now, POLICY).orElseThrow();
            assertThat(action).isInstanceOf(FixedDepositAction.SendCredit.class);
            assertThat(((FixedDepositAction.SendCredit) action).operationId()).isEqualTo(payoutOp(d));
            if (first != null) {
                assertThat(action).isEqualTo(first);
            }
            first = action;
        }
        d.onTimeout(d.nextTimeoutAt(), POLICY);

        assertThat(d.status()).isEqualTo(FixedDepositStatus.REQUIRES_ATTENTION);
        assertThat(d.attentionReason()).isEqualTo(AttentionReason.PAYOUT_TIMEOUT);
    }

    // AC-010-08: ACTIVE never times out
    @Test
    void onTimeout_inActiveOrFinalStates_isANoOp() {
        FixedDeposit active = active();
        assertThat(active.onTimeout(T0.plus(Duration.ofDays(9999)), POLICY)).isEmpty();
        assertThat(active.status()).isEqualTo(FixedDepositStatus.ACTIVE);

        FixedDeposit paid = maturing();
        paid.onCredited(payoutOp(paid), T0.plusSeconds(100));
        assertThat(paid.onTimeout(T0.plus(Duration.ofDays(9999)), POLICY)).isEmpty();
        assertThat(paid.status()).isEqualTo(FixedDepositStatus.PAID);
    }

    // AC-010-09: replies that do not fit the state or the step are refused and change nothing
    @Test
    void repliesThatDoNotFit_areRefusedByTheDomain_andChangeNothing() {
        FixedDeposit p = pending();
        assertThatThrownBy(() -> p.onCredited(payoutOp(p), T0)).isInstanceOf(InvalidTransitionException.class);
        assertThatThrownBy(() -> p.onCreditRejected(payoutOp(p), "X", T0))
                .isInstanceOf(InvalidTransitionException.class);
        assertThatThrownBy(() -> p.onDebited(UUID.randomUUID(), T0, DAY))
                .isInstanceOf(InvalidTransitionException.class);
        assertThatThrownBy(() -> p.onDebited(payoutOp(p), T0, DAY)).isInstanceOf(InvalidTransitionException.class);
        assertThat(p.status()).isEqualTo(FixedDepositStatus.PENDING);

        FixedDeposit a = active();
        assertThatThrownBy(() -> a.onDebited(debitOp(a), T0, DAY)).isInstanceOf(InvalidTransitionException.class);
        assertThatThrownBy(() -> a.onDebitRejected(debitOp(a), "X", T0))
                .isInstanceOf(InvalidTransitionException.class);
        assertThatThrownBy(() -> a.onCredited(payoutOp(a), T0)).isInstanceOf(InvalidTransitionException.class);
        assertThat(a.status()).isEqualTo(FixedDepositStatus.ACTIVE);

        FixedDeposit m = maturing();
        assertThatThrownBy(() -> m.onDebited(debitOp(m), T0, DAY)).isInstanceOf(InvalidTransitionException.class);
        assertThatThrownBy(() -> m.onCredited(debitOp(m), T0)).isInstanceOf(InvalidTransitionException.class);
        assertThat(m.status()).isEqualTo(FixedDepositStatus.MATURING);

        FixedDeposit paid = maturing();
        paid.onCredited(payoutOp(paid), T0);
        assertThatThrownBy(() -> paid.onCredited(payoutOp(paid), T0)).isInstanceOf(InvalidTransitionException.class);
        assertThatThrownBy(() -> paid.onCreditRejected(payoutOp(paid), "X", T0))
                .isInstanceOf(InvalidTransitionException.class);
        assertThat(paid.status()).isEqualTo(FixedDepositStatus.PAID);

        FixedDeposit failed = pending();
        failed.onDebitRejected(debitOp(failed), "INSUFFICIENT_FUNDS", T0);
        assertThatThrownBy(() -> failed.onDebited(debitOp(failed), T0, DAY))
                .isInstanceOf(InvalidTransitionException.class);
        assertThat(failed.status()).isEqualTo(FixedDepositStatus.FAILED);
    }

    // AC-010-01: operation ids are deterministic and distinct per step
    @Test
    void operationIds_areDeterministicPerDepositAndStep() {
        UUID id = UUID.randomUUID();

        assertThat(FixedDeposit.debitOperationId(id)).isEqualTo(
                UUID.nameUUIDFromBytes((id + ":debit").getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertThat(FixedDeposit.payoutOperationId(id)).isEqualTo(
                UUID.nameUUIDFromBytes((id + ":payout").getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertThat(FixedDeposit.debitOperationId(id)).isNotEqualTo(FixedDeposit.payoutOperationId(id));
    }
}
