package com.homebanking.transfers.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The state machine of docs/EVENTS.md as plain unit tests (no Spring): every transition and every invalid one. */
class TransferStateMachineTest {

    private static final Instant T0 = Instant.parse("2026-12-09T10:00:00Z");
    private static final Instant T1 = Instant.parse("2026-12-09T10:00:05Z");
    private static final UUID USER = UUID.randomUUID();

    private final UUID id = UUID.randomUUID();

    private Transfer pending() {
        return Transfer.start(id, "1111111111", "2222222222", USER,
                Money.of(new BigDecimal("100.00"), Currency.ARS), "rent", T0);
    }

    private static UUID op(UUID transferId, String step) {
        return UUID.nameUUIDFromBytes((transferId + ":" + step).getBytes(StandardCharsets.UTF_8));
    }

    enum Scenario { PENDING, DEBITED, COMPENSATING, COMPLETED, FAILED_NOT_COMPENSATED, FAILED_COMPENSATED, REQUIRES_ATTENTION }

    private Transfer in(Scenario scenario) {
        Transfer t = pending();
        switch (scenario) {
            case PENDING -> { }
            case DEBITED -> t.onDebited(op(id, "debit"), T0);
            case COMPENSATING -> {
                t.onDebited(op(id, "debit"), T0);
                t.onCreditRejected(op(id, "credit"), "ACCOUNT_NOT_FOUND", T0);
            }
            case COMPLETED -> {
                t.onDebited(op(id, "debit"), T0);
                t.onCredited(op(id, "credit"), T0);
            }
            case FAILED_NOT_COMPENSATED -> t.onDebitRejected(op(id, "debit"), "INSUFFICIENT_FUNDS", T0);
            case FAILED_COMPENSATED -> {
                t.onDebited(op(id, "debit"), T0);
                t.onCreditRejected(op(id, "credit"), "ACCOUNT_NOT_FOUND", T0);
                t.onCredited(op(id, "reversal"), T0);
            }
            case REQUIRES_ATTENTION -> {
                t.onDebited(op(id, "debit"), T0);
                t.onCreditRejected(op(id, "credit"), "ACCOUNT_NOT_FOUND", T0);
                t.onCreditRejected(op(id, "reversal"), "ACCOUNT_NOT_FOUND", T0);
            }
        }
        return t;
    }

    // ------------------------------------------------------------------ valid transitions

    // AC-004-01 (initial state and debit command)
    @Test
    void start_createsPendingTransferAndDebitCommandWithDeterministicOperationId() {
        Transfer t = pending();

        assertThat(t.status()).isEqualTo(TransferStatus.PENDING);
        assertThat(t.failureReason()).isNull();
        assertThat(t.compensated()).isFalse();
        TransferAction.SendDebit debit = t.debitCommand();
        assertThat(debit.operationId()).isEqualTo(op(id, "debit"));
        assertThat(debit.sagaId()).isEqualTo(id);
        assertThat(debit.accountNumber()).isEqualTo("1111111111");
        assertThat(debit.requestedBy()).isEqualTo(USER);
        assertThat(debit.entryType()).isEqualTo(EntryType.TRANSFER_OUT);
        assertThat(debit.amount().amount()).isEqualByComparingTo("100.00");
    }

    @Test
    void operationIds_areDeterministicAndDifferentPerStep() {
        assertThat(Transfer.debitOperationId(id)).isEqualTo(op(id, "debit")).isEqualTo(Transfer.debitOperationId(id));
        assertThat(Transfer.creditOperationId(id)).isEqualTo(op(id, "credit"));
        assertThat(Transfer.reversalOperationId(id)).isEqualTo(op(id, "reversal"));
        assertThat(Set.of(Transfer.debitOperationId(id), Transfer.creditOperationId(id),
                Transfer.reversalOperationId(id))).hasSize(3);
        assertThat(Transfer.debitOperationId(UUID.randomUUID())).isNotEqualTo(Transfer.debitOperationId(id));
    }

    // AC-004-03
    @Test
    void onDebited_inPending_movesToDebitedAndSendsCreditToDestination() {
        Transfer t = pending();

        TransferAction action = t.onDebited(op(id, "debit"), T1);

        assertThat(t.status()).isEqualTo(TransferStatus.DEBITED);
        assertThat(t.updatedAt()).isEqualTo(T1);
        assertThat(action).isInstanceOfSatisfying(TransferAction.SendCredit.class, credit -> {
            assertThat(credit.operationId()).isEqualTo(op(id, "credit"));
            assertThat(credit.sagaId()).isEqualTo(id);
            assertThat(credit.accountNumber()).isEqualTo("2222222222");
            assertThat(credit.entryType()).isEqualTo(EntryType.TRANSFER_IN);
            assertThat(credit.amount().amount()).isEqualByComparingTo("100.00");
        });
    }

    // AC-004-04
    @Test
    void onCredited_forCreditStepInDebited_completesAndPublishesCompleted() {
        Transfer t = in(Scenario.DEBITED);

        TransferAction action = t.onCredited(op(id, "credit"), T1);

        assertThat(t.status()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(t.compensated()).isFalse();
        assertThat(action).isInstanceOfSatisfying(TransferAction.PublishCompleted.class, c -> {
            assertThat(c.transferId()).isEqualTo(id);
            assertThat(c.sourceAccountNumber()).isEqualTo("1111111111");
            assertThat(c.destinationAccountNumber()).isEqualTo("2222222222");
        });
    }

    // AC-004-05
    @Test
    void onDebitRejected_inPending_failsWithReasonNotCompensated() {
        Transfer t = pending();

        TransferAction action = t.onDebitRejected(op(id, "debit"), "INSUFFICIENT_FUNDS", T1);

        assertThat(t.status()).isEqualTo(TransferStatus.FAILED);
        assertThat(t.failureReason()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(t.compensated()).isFalse();
        assertThat(action).isInstanceOfSatisfying(TransferAction.PublishFailed.class, f -> {
            assertThat(f.reason()).isEqualTo("INSUFFICIENT_FUNDS");
            assertThat(f.compensated()).isFalse();
            assertThat(f.transferId()).isEqualTo(id);
        });
    }

    // AC-004-06
    @Test
    void onCreditRejected_forCreditStep_movesToCompensatingAndSendsReversalToSource() {
        Transfer t = in(Scenario.DEBITED);

        TransferAction action = t.onCreditRejected(op(id, "credit"), "ACCOUNT_NOT_FOUND", T1);

        assertThat(t.status()).isEqualTo(TransferStatus.COMPENSATING);
        assertThat(action).isInstanceOfSatisfying(TransferAction.SendCredit.class, reversal -> {
            assertThat(reversal.operationId()).isEqualTo(op(id, "reversal"));
            assertThat(reversal.accountNumber()).isEqualTo("1111111111");
            assertThat(reversal.entryType()).isEqualTo(EntryType.TRANSFER_REVERSAL);
            assertThat(reversal.amount().amount()).isEqualByComparingTo("100.00");
        });
    }

    // AC-004-06
    @Test
    void onCredited_forReversalStep_failsWithCompensatedTrueAndOriginalReason() {
        Transfer t = in(Scenario.COMPENSATING);

        TransferAction action = t.onCredited(op(id, "reversal"), T1);

        assertThat(t.status()).isEqualTo(TransferStatus.FAILED);
        assertThat(t.compensated()).isTrue();
        assertThat(t.failureReason()).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(action).isInstanceOfSatisfying(TransferAction.PublishFailed.class, f -> {
            assertThat(f.compensated()).isTrue();
            assertThat(f.reason()).isEqualTo("ACCOUNT_NOT_FOUND");
        });
    }

    // AC-004-07
    @Test
    void onCreditRejected_forReversalStep_requiresAttention() {
        Transfer t = in(Scenario.COMPENSATING);

        t.onCreditRejected(op(id, "reversal"), "ACCOUNT_NOT_FOUND", T1);

        assertThat(t.status()).isEqualTo(TransferStatus.REQUIRES_ATTENTION);
        assertThat(t.status().isFinal()).isTrue();
    }

    @Test
    void finalStates_areCompletedFailedAndRequiresAttentionOnly() {
        assertThat(Stream.of(TransferStatus.values()).filter(TransferStatus::isFinal))
                .containsExactlyInAnyOrder(TransferStatus.COMPLETED, TransferStatus.FAILED,
                        TransferStatus.REQUIRES_ATTENTION);
    }

    // ------------------------------------------------------------------ invalid transitions

    private enum Reply { DEBITED, DEBIT_REJECTED, CREDITED, CREDIT_REJECTED }

    private static TransferAction apply(Transfer t, Reply reply, UUID operationId) {
        return switch (reply) {
            case DEBITED -> t.onDebited(operationId, T1);
            case DEBIT_REJECTED -> t.onDebitRejected(operationId, "INSUFFICIENT_FUNDS", T1);
            case CREDITED -> t.onCredited(operationId, T1);
            case CREDIT_REJECTED -> t.onCreditRejected(operationId, "ACCOUNT_NOT_FOUND", T1);
        };
    }

    /** The only 6 (state, reply, step) combinations of the diagram. */
    private static boolean isValid(Scenario s, Reply r, String step) {
        return (s == Scenario.PENDING && r == Reply.DEBITED && step.equals("debit"))
                || (s == Scenario.PENDING && r == Reply.DEBIT_REJECTED && step.equals("debit"))
                || (s == Scenario.DEBITED && r == Reply.CREDITED && step.equals("credit"))
                || (s == Scenario.DEBITED && r == Reply.CREDIT_REJECTED && step.equals("credit"))
                || (s == Scenario.COMPENSATING && r == Reply.CREDITED && step.equals("reversal"))
                || (s == Scenario.COMPENSATING && r == Reply.CREDIT_REJECTED && step.equals("reversal"));
    }

    static Stream<Arguments> invalidCombinations() {
        List<Arguments> args = new ArrayList<>();
        for (Scenario s : Scenario.values()) {
            for (Reply r : Reply.values()) {
                for (String step : List.of("debit", "credit", "reversal", "random")) {
                    if (!isValid(s, r, step)) {
                        args.add(Arguments.of(s, r, step));
                    }
                }
            }
        }
        return args.stream();
    }

    // AC-004-09, D-004-04: the domain rejects anything outside the diagram and leaves the transfer untouched
    @ParameterizedTest(name = "{0} + {1} for step {2} is rejected")
    @MethodSource("invalidCombinations")
    void anyReplyOutsideTheDiagram_isRejectedAndChangesNothing(Scenario scenario, Reply reply, String step) {
        Transfer t = in(scenario);
        TransferStatus status = t.status();
        String reason = t.failureReason();
        boolean compensated = t.compensated();
        Instant updatedAt = t.updatedAt();
        UUID operationId = step.equals("random") ? UUID.randomUUID() : op(id, step);

        assertThatThrownBy(() -> apply(t, reply, operationId)).isInstanceOf(InvalidTransitionException.class);

        assertThat(t.status()).isEqualTo(status);
        assertThat(t.failureReason()).isEqualTo(reason);
        assertThat(t.compensated()).isEqualTo(compensated);
        assertThat(t.updatedAt()).isEqualTo(updatedAt);
    }

    // AC-004-08: the same reply twice
    @Test
    void sameReplyAppliedTwice_secondIsRejected() {
        Transfer t = pending();
        t.onDebited(op(id, "debit"), T0);

        assertThatThrownBy(() -> t.onDebited(op(id, "debit"), T1)).isInstanceOf(InvalidTransitionException.class);
        assertThat(t.status()).isEqualTo(TransferStatus.DEBITED);
    }

    // D-004-02
    @Test
    void start_withDescriptionOf141Characters_isRejected_andOf140or_null_isAccepted() {
        Money m = Money.of(new BigDecimal("1.00"), Currency.ARS);
        assertThatThrownBy(() -> Transfer.start(id, "1", "2", USER, m, "x".repeat(141), T0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Transfer.start(id, "1", "2", USER, m, "x".repeat(140), T0).description()).hasSize(140);
        assertThat(Transfer.start(id, "1", "2", USER, m, null, T0).description()).isNull();
    }
}
