package com.homebanking.transfers.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC-008 in the domain: {@code Transfer.onTimeout}, the deadline of every waiting state and the backoff formula. */
class TransferTimeoutTest {

    private static final Instant T0 = Instant.parse("2026-12-12T10:00:00Z");
    private static final UUID USER = UUID.randomUUID();
    /** 10 s, x2, cap 30 s, 4 attempts: timeouts 10, 20, 30 (40 capped), 30. */
    private static final TimeoutPolicy POLICY = new TimeoutPolicy(Duration.ofSeconds(10), 2, Duration.ofSeconds(30), 4);

    private final UUID id = UUID.randomUUID();

    private Transfer pending() {
        return Transfer.start(id, "1111111111", "2222222222", USER,
                Money.of(new BigDecimal("100.00"), Currency.ARS), "rent", T0, POLICY, "corr-1");
    }

    private static UUID op(UUID transferId, String step) {
        return UUID.nameUUIDFromBytes((transferId + ":" + step).getBytes(StandardCharsets.UTF_8));
    }

    private Transfer debited(Instant now) {
        Transfer t = pending();
        t.onDebited(op(id, "debit"), now, POLICY);
        return t;
    }

    private Transfer compensating(Instant now) {
        Transfer t = debited(T0);
        t.onCreditRejected(op(id, "credit"), "ACCOUNT_NOT_FOUND", now, POLICY);
        return t;
    }

    private static void assertNoMessageToSend(Optional<TransferAction> action) {
        assertThat(action).isPresent();
        assertThat(action.get()).isNotInstanceOf(TransferAction.SendDebit.class)
                .isNotInstanceOf(TransferAction.SendCredit.class)
                .isNotInstanceOf(TransferAction.PublishCompleted.class)
                .isNotInstanceOf(TransferAction.PublishFailed.class);
    }

    // ------------------------------------------------------------------ deadlines when a step starts

    @Test
    void start_setsOneAttemptAndDeadlineAtTimeoutOne() {
        Transfer t = pending();

        assertThat(t.status()).isEqualTo(TransferStatus.PENDING);
        assertThat(t.stepAttempts()).isEqualTo(1);
        assertThat(t.nextTimeoutAt()).isEqualTo(T0.plusSeconds(10));
        assertThat(t.attentionReason()).isNull();
    }

    @Test
    void everyTransitionIntoAWaitingState_resetsAttemptsAndSetsDeadline() {
        Instant later = T0.plusSeconds(100);
        Transfer t = pending();
        t.onTimeout(T0.plusSeconds(10), POLICY); // attempts = 2

        t.onDebited(op(id, "debit"), later, POLICY);

        assertThat(t.status()).isEqualTo(TransferStatus.DEBITED);
        assertThat(t.stepAttempts()).isEqualTo(1);
        assertThat(t.nextTimeoutAt()).isEqualTo(later.plusSeconds(10));

        Instant evenLater = later.plusSeconds(500);
        t.onTimeout(later.plusSeconds(10), POLICY); // attempts = 2 again
        t.onCreditRejected(op(id, "credit"), "ACCOUNT_NOT_FOUND", evenLater, POLICY);

        assertThat(t.status()).isEqualTo(TransferStatus.COMPENSATING);
        assertThat(t.stepAttempts()).isEqualTo(1);
        assertThat(t.nextTimeoutAt()).isEqualTo(evenLater.plusSeconds(10));
    }

    @Test
    void everyTransitionIntoAFinalState_clearsTheDeadline() {
        Transfer completed = debited(T0);
        completed.onCredited(op(id, "credit"), T0.plusSeconds(1), POLICY);
        assertThat(completed.status()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(completed.nextTimeoutAt()).isNull();
        assertThat(completed.attentionReason()).isNull();

        Transfer rejected = pending();
        rejected.onDebitRejected(op(id, "debit"), "INSUFFICIENT_FUNDS", T0.plusSeconds(1), POLICY);
        assertThat(rejected.status()).isEqualTo(TransferStatus.FAILED);
        assertThat(rejected.nextTimeoutAt()).isNull();

        Transfer compensated = compensating(T0);
        compensated.onCredited(op(id, "reversal"), T0.plusSeconds(1), POLICY);
        assertThat(compensated.status()).isEqualTo(TransferStatus.FAILED);
        assertThat(compensated.nextTimeoutAt()).isNull();
        assertThat(compensated.attentionReason()).isNull();
    }

    // AC-008-10
    @Test
    void reversalRejected_requiresAttentionWithReversalRejectedAndNoDeadline() {
        Transfer t = compensating(T0);

        t.onCreditRejected(op(id, "reversal"), "ACCOUNT_NOT_FOUND", T0.plusSeconds(1), POLICY);

        assertThat(t.status()).isEqualTo(TransferStatus.REQUIRES_ATTENTION);
        assertThat(t.attentionReason()).isEqualTo(AttentionReason.REVERSAL_REJECTED);
        assertThat(t.nextTimeoutAt()).isNull();
        assertThat(t.failureReason()).isEqualTo("ACCOUNT_NOT_FOUND");
    }

    // ------------------------------------------------------------------ onTimeout: when it does nothing

    // AC-008-03: never before the deadline; exactly at it, yes
    @Test
    void onTimeout_oneNanosecondBeforeDeadline_isNoOp() {
        Transfer t = pending();

        Optional<TransferAction> action = t.onTimeout(T0.plusSeconds(10).minusNanos(1), POLICY);

        assertThat(action).isEmpty();
        assertThat(t.stepAttempts()).isEqualTo(1);
        assertThat(t.nextTimeoutAt()).isEqualTo(T0.plusSeconds(10));
        assertThat(t.status()).isEqualTo(TransferStatus.PENDING);
    }

    // AC-008-03
    @Test
    void onTimeout_exactlyAtDeadline_resends() {
        Transfer t = pending();

        Optional<TransferAction> action = t.onTimeout(T0.plusSeconds(10), POLICY);

        assertThat(action).isPresent();
        assertThat(t.stepAttempts()).isEqualTo(2);
    }

    @Test
    void onTimeout_longAfterDeadline_resendsOnceAndNextDeadlineCountsFromNow() {
        Transfer t = pending();
        Instant now = T0.plusSeconds(3600);

        Optional<TransferAction> action = t.onTimeout(now, POLICY);

        assertThat(action).isPresent();
        assertThat(t.stepAttempts()).isEqualTo(2);
        assertThat(t.nextTimeoutAt()).isEqualTo(now.plusSeconds(20));
        assertThat(t.onTimeout(now, POLICY)).as("not due again at the same instant").isEmpty();
        assertThat(t.stepAttempts()).isEqualTo(2);
    }

    // AC-008-06
    @ParameterizedTest
    @EnumSource(value = TransferStatus.class, names = {"COMPLETED", "FAILED", "REQUIRES_ATTENTION"})
    void onTimeout_inFinalStates_isNoOpAndNeverThrows(TransferStatus finalStatus) {
        Transfer t = switch (finalStatus) {
            case COMPLETED -> {
                Transfer c = debited(T0);
                c.onCredited(op(id, "credit"), T0, POLICY);
                yield c;
            }
            case FAILED -> {
                Transfer f = pending();
                f.onDebitRejected(op(id, "debit"), "INSUFFICIENT_FUNDS", T0, POLICY);
                yield f;
            }
            default -> {
                Transfer r = compensating(T0);
                r.onCreditRejected(op(id, "reversal"), "ACCOUNT_NOT_FOUND", T0, POLICY);
                yield r;
            }
        };
        Instant updatedAt = t.updatedAt();

        Optional<TransferAction> action = t.onTimeout(T0.plus(Duration.ofDays(1)), POLICY);

        assertThat(action).isEmpty();
        assertThat(t.status()).isEqualTo(finalStatus);
        assertThat(t.updatedAt()).isEqualTo(updatedAt);
        assertThat(t.nextTimeoutAt()).isNull();
    }

    // ------------------------------------------------------------------ onTimeout: re-send

    // AC-008-01
    @Test
    void onTimeout_inPending_returnsTheSameDebitCommand() {
        Transfer t = pending();
        TransferAction.SendDebit original = t.debitCommand();

        Optional<TransferAction> action = t.onTimeout(T0.plusSeconds(10), POLICY);

        assertThat(action).contains(original);
        assertThat(((TransferAction.SendDebit) action.get()).operationId()).isEqualTo(op(id, "debit"));
        assertThat(t.status()).isEqualTo(TransferStatus.PENDING);
    }

    // AC-008-02
    @Test
    void onTimeout_inDebited_returnsTheSameCreditCommandToTheDestination() {
        Transfer t = pending();
        TransferAction original = t.onDebited(op(id, "debit"), T0, POLICY);

        Optional<TransferAction> action = t.onTimeout(T0.plusSeconds(10), POLICY);

        assertThat(action).contains(original);
        TransferAction.SendCredit credit = (TransferAction.SendCredit) action.get();
        assertThat(credit.operationId()).isEqualTo(op(id, "credit"));
        assertThat(credit.accountNumber()).isEqualTo("2222222222");
        assertThat(credit.entryType()).isEqualTo(EntryType.TRANSFER_IN);
        assertThat(t.status()).isEqualTo(TransferStatus.DEBITED);
        assertThat(t.stepAttempts()).isEqualTo(2);
    }

    // AC-008-02
    @Test
    void onTimeout_inCompensating_returnsTheSameReversalToTheSource() {
        Transfer t = debited(T0);
        TransferAction original = t.onCreditRejected(op(id, "credit"), "ACCOUNT_NOT_FOUND", T0, POLICY);

        Optional<TransferAction> action = t.onTimeout(T0.plusSeconds(10), POLICY);

        assertThat(action).contains(original);
        TransferAction.SendCredit reversal = (TransferAction.SendCredit) action.get();
        assertThat(reversal.operationId()).isEqualTo(op(id, "reversal"));
        assertThat(reversal.accountNumber()).isEqualTo("1111111111");
        assertThat(reversal.entryType()).isEqualTo(EntryType.TRANSFER_REVERSAL);
        assertThat(t.status()).isEqualTo(TransferStatus.COMPENSATING);
        assertThat(t.failureReason()).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(t.compensated()).isFalse();
    }

    // AC-008-03: the full schedule, with the cap
    @Test
    void onTimeout_followsTheBackoffScheduleAndGivesUpAfterMaxAttempts() {
        Transfer t = pending();
        Instant now = T0;

        now = now.plusSeconds(10); // timeout(1)
        assertThat(t.onTimeout(now, POLICY)).isPresent();
        assertThat(t.stepAttempts()).isEqualTo(2);
        assertThat(t.nextTimeoutAt()).isEqualTo(now.plusSeconds(20)); // timeout(2)

        now = now.plusSeconds(20);
        assertThat(t.onTimeout(now, POLICY)).isPresent();
        assertThat(t.stepAttempts()).isEqualTo(3);
        assertThat(t.nextTimeoutAt()).as("timeout(3) = 40 s capped to 30 s").isEqualTo(now.plusSeconds(30));

        now = now.plusSeconds(30);
        assertThat(t.onTimeout(now, POLICY)).isPresent();
        assertThat(t.stepAttempts()).isEqualTo(4);
        assertThat(t.nextTimeoutAt()).as("timeout(4) capped").isEqualTo(now.plusSeconds(30));

        now = now.plusSeconds(30);
        Optional<TransferAction> last = t.onTimeout(now, POLICY);
        assertNoMessageToSend(last);
        assertThat(t.status()).isEqualTo(TransferStatus.REQUIRES_ATTENTION);
        assertThat(t.stepAttempts()).as("nothing was sent: attempts unchanged").isEqualTo(4);
    }

    // ------------------------------------------------------------------ onTimeout: giving up

    private static Transfer exhaust(Transfer t, TimeoutPolicy policy, Instant start) {
        Instant now = start;
        for (int i = 1; i < policy.maxAttempts(); i++) {
            now = t.nextTimeoutAt();
            assertThat(t.onTimeout(now, policy)).isPresent();
        }
        return t;
    }

    // AC-008-05
    @Test
    void onTimeout_attemptsExhaustedInPending_requiresAttentionDebitTimeout() {
        Transfer t = exhaust(pending(), POLICY, T0);

        Optional<TransferAction> action = t.onTimeout(t.nextTimeoutAt(), POLICY);

        assertNoMessageToSend(action);
        assertThat(t.status()).isEqualTo(TransferStatus.REQUIRES_ATTENTION);
        assertThat(t.attentionReason()).isEqualTo(AttentionReason.DEBIT_TIMEOUT);
        assertThat(t.nextTimeoutAt()).isNull();
        assertThat(t.failureReason()).isNull();
        assertThat(t.compensated()).isFalse();
    }

    // AC-008-05
    @Test
    void onTimeout_attemptsExhaustedInDebited_requiresAttentionCreditTimeout() {
        Transfer t = debited(T0);
        exhaust(t, POLICY, T0);

        Optional<TransferAction> action = t.onTimeout(t.nextTimeoutAt(), POLICY);

        assertNoMessageToSend(action);
        assertThat(t.status()).isEqualTo(TransferStatus.REQUIRES_ATTENTION);
        assertThat(t.attentionReason()).isEqualTo(AttentionReason.CREDIT_TIMEOUT);
        assertThat(t.nextTimeoutAt()).isNull();
        assertThat(t.failureReason()).isNull();
        assertThat(t.compensated()).isFalse();
    }

    // AC-008-05
    @Test
    void onTimeout_attemptsExhaustedInCompensating_requiresAttentionReversalTimeout_keepsFailureReason() {
        Transfer t = compensating(T0);
        exhaust(t, POLICY, T0);

        Optional<TransferAction> action = t.onTimeout(t.nextTimeoutAt(), POLICY);

        assertNoMessageToSend(action);
        assertThat(t.status()).isEqualTo(TransferStatus.REQUIRES_ATTENTION);
        assertThat(t.attentionReason()).isEqualTo(AttentionReason.REVERSAL_TIMEOUT);
        assertThat(t.nextTimeoutAt()).isNull();
        assertThat(t.failureReason()).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(t.compensated()).isFalse();
    }

    // AC-008-05, AC-008-06: giving up is final; another timeout does nothing
    @Test
    void onTimeout_afterGivingUp_isNoOp() {
        Transfer t = exhaust(pending(), POLICY, T0);
        t.onTimeout(t.nextTimeoutAt(), POLICY);

        assertThat(t.onTimeout(T0.plus(Duration.ofDays(1)), POLICY)).isEmpty();
        assertThat(t.attentionReason()).isEqualTo(AttentionReason.DEBIT_TIMEOUT);
    }

    // AC-008-05: before the attempts are used up, the saga never gives up
    @Test
    void onTimeout_withAttemptsLeft_neverGivesUp() {
        TimeoutPolicy many = new TimeoutPolicy(Duration.ofSeconds(1), 1, Duration.ofSeconds(1), 50);
        Transfer t = Transfer.start(id, "1111111111", "2222222222", USER,
                Money.of(new BigDecimal("1.00"), Currency.ARS), null, T0, many, "c");
        Instant now = T0;
        for (int i = 1; i < 50; i++) {
            now = now.plusSeconds(1);
            assertThat(t.onTimeout(now, many)).isPresent();
            assertThat(t.status()).isEqualTo(TransferStatus.PENDING);
            assertThat(t.stepAttempts()).isEqualTo(i + 1);
        }
        now = now.plusSeconds(1);
        assertNoMessageToSend(t.onTimeout(now, many));
        assertThat(t.status()).isEqualTo(TransferStatus.REQUIRES_ATTENTION);
    }

    @Test
    void onTimeout_withMaxAttemptsOne_givesUpAtTheFirstTimeout() {
        TimeoutPolicy once = new TimeoutPolicy(Duration.ofSeconds(10), 2, Duration.ofSeconds(30), 1);
        Transfer t = Transfer.start(id, "1111111111", "2222222222", USER,
                Money.of(new BigDecimal("1.00"), Currency.ARS), null, T0, once, "c");

        assertThat(t.onTimeout(T0.plusSeconds(10).minusMillis(1), once)).isEmpty();
        assertNoMessageToSend(t.onTimeout(T0.plusSeconds(10), once));

        assertThat(t.status()).isEqualTo(TransferStatus.REQUIRES_ATTENTION);
        assertThat(t.attentionReason()).isEqualTo(AttentionReason.DEBIT_TIMEOUT);
    }

    // ------------------------------------------------------------------ a restored transfer behaves the same

    @Test
    void restoredWaitingTransfer_timesOutLikeTheOriginal() {
        Transfer restored = Transfer.restore(id, "1111111111", "2222222222", USER,
                Money.of(new BigDecimal("100.00"), Currency.ARS), "rent", TransferStatus.DEBITED, null, null, false,
                T0, T0, 3, T0.plusSeconds(30), null, "corr-1");

        assertThat(restored.onTimeout(T0.plusSeconds(29), POLICY)).isEmpty();
        Optional<TransferAction> action = restored.onTimeout(T0.plusSeconds(30), POLICY);

        assertThat(action).isPresent();
        assertThat(((TransferAction.SendCredit) action.get()).operationId()).isEqualTo(op(id, "credit"));
        assertThat(restored.stepAttempts()).isEqualTo(4);
        assertThat(restored.nextTimeoutAt()).isEqualTo(T0.plusSeconds(60));
    }

    // ------------------------------------------------------------------ backoff formula: timeout(n) = min(first * multiplier^(n-1), max)

    // AC-008-03: defaults of D-008-03
    @ParameterizedTest
    @CsvSource({"1,30", "2,60", "3,120", "4,240", "5,300", "6,300", "20,300"})
    void timeout_withDefaults_waits30s1m2m4mAndCapsAtFiveMinutes(int attempt, long seconds) {
        TimeoutPolicy defaults = TimeoutPolicy.defaults();

        assertThat(defaults.timeout(attempt)).isEqualTo(Duration.ofSeconds(seconds));
        assertThat(defaults.maxAttempts()).isEqualTo(4);
    }

    // AC-008-03: D-008-03, the saga gives up about 7.5 minutes after the step started
    @Test
    void defaults_giveUpSevenAndAHalfMinutesAfterTheStepStarted() {
        TimeoutPolicy defaults = TimeoutPolicy.defaults();
        Transfer t = Transfer.start(id, "1111111111", "2222222222", USER,
                Money.of(new BigDecimal("1.00"), Currency.ARS), null, T0, defaults, "c");
        Instant now = T0;
        while (t.status() == TransferStatus.PENDING) {
            now = t.nextTimeoutAt();
            t.onTimeout(now, defaults);
        }

        assertThat(Duration.between(T0, now)).isEqualTo(Duration.ofSeconds(450));
        assertThat(t.attentionReason()).isEqualTo(AttentionReason.DEBIT_TIMEOUT);
    }

    // AC-008-03: exactly at the cap, just below it and above it
    @Test
    void timeout_atTheCapBoundary() {
        TimeoutPolicy policy = new TimeoutPolicy(Duration.ofSeconds(10), 2, Duration.ofSeconds(40), 10);

        assertThat(policy.timeout(3)).as("10*2^2 = 40 = max").isEqualTo(Duration.ofSeconds(40));
        assertThat(policy.timeout(2)).isEqualTo(Duration.ofSeconds(20));
        assertThat(policy.timeout(4)).as("80 capped to 40").isEqualTo(Duration.ofSeconds(40));
    }

    // AC-008-03: other multipliers (configuration, not hard-coded)
    @Test
    void timeout_withMultiplierThree_triplesEachStepUpToTheCap() {
        TimeoutPolicy triple = new TimeoutPolicy(Duration.ofSeconds(5), 3, Duration.ofSeconds(100), 5);

        assertThat(triple.timeout(1)).isEqualTo(Duration.ofSeconds(5));
        assertThat(triple.timeout(2)).isEqualTo(Duration.ofSeconds(15));
        assertThat(triple.timeout(3)).isEqualTo(Duration.ofSeconds(45));
        assertThat(triple.timeout(4)).as("135 capped").isEqualTo(Duration.ofSeconds(100));
        assertThat(triple.timeout(5)).isEqualTo(Duration.ofSeconds(100));
    }

    // AC-008-03: multiplier 1 = constant wait
    @Test
    void timeout_withMultiplierOne_isConstant() {
        TimeoutPolicy constant = new TimeoutPolicy(Duration.ofMillis(200), 1, Duration.ofSeconds(5), 4);

        assertThat(constant.timeout(1)).isEqualTo(Duration.ofMillis(200));
        assertThat(constant.timeout(4)).isEqualTo(Duration.ofMillis(200));
    }

    // AC-008-03: a huge attempt number must not overflow past the cap
    @Test
    void timeout_withHugeAttemptNumber_isTheCap() {
        TimeoutPolicy policy = TimeoutPolicy.defaults();

        assertThat(policy.timeout(100)).isEqualTo(Duration.ofMinutes(5));
        assertThat(policy.timeout(5_000)).isEqualTo(Duration.ofMinutes(5));
    }
}
