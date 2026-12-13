package com.homebanking.fixeddeposits.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * AC-010-08 (SPEC-008 rules): timeout(1)=10s, timeout(2)=20s, timeout(3)=30s (cap), timeout(4)=30s; 4 attempts (the
 * first send + 3 re-sends). The clock is moved by the test and one scan is run by hand.
 */
@ExtendWith(OutputCaptureExtension.class)
class FixedDepositTimeoutIntegrationTest extends FixedDepositsIntegrationTestSupport {

    private void advanceAndScan(Duration duration) {
        clock.advance(duration);
        timeouts.resendDueCommands();
    }

    // AC-010-08: PENDING re-sends the same debit with backoff, then gives up
    @Test
    void pendingWithoutReply_resendsTheSameDebitWithBackoff_thenRequiresAttentionDebitTimeout(CapturedOutput output)
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Dep dep = newDeposit(commands);
        assertThat(stepAttempts(dep.id())).isEqualTo(1);

        advanceAndScan(Duration.ofMillis(9_999)); // not yet
        assertThat(debitCommands(dep.id())).isEqualTo(1);
        assertThat(stepAttempts(dep.id())).isEqualTo(1);

        advanceAndScan(Duration.ofMillis(1)); // exactly timeout(1)
        assertThat(debitCommands(dep.id())).isEqualTo(2);
        assertThat(stepAttempts(dep.id())).isEqualTo(2);
        assertThat(status(dep.id())).isEqualTo("PENDING");

        advanceAndScan(Duration.ofSeconds(19)); // timeout(2) = 20s not reached
        assertThat(debitCommands(dep.id())).isEqualTo(2);
        advanceAndScan(Duration.ofSeconds(1));
        assertThat(debitCommands(dep.id())).isEqualTo(3);

        advanceAndScan(Duration.ofSeconds(29)); // timeout(3) = 30s (cap)
        assertThat(debitCommands(dep.id())).isEqualTo(3);
        advanceAndScan(Duration.ofSeconds(1));
        assertThat(debitCommands(dep.id())).isEqualTo(4);
        assertThat(stepAttempts(dep.id())).isEqualTo(4);
        assertThat(status(dep.id())).isEqualTo("PENDING");

        advanceAndScan(Duration.ofSeconds(30)); // last attempt expired: give up
        assertThat(status(dep.id())).isEqualTo("REQUIRES_ATTENTION");
        assertThat(attentionReason(dep.id())).isEqualTo("DEBIT_TIMEOUT");
        assertThat(debitCommands(dep.id())).as("nothing is sent when giving up").isEqualTo(4);
        assertThat(nextTimeoutAt(dep.id())).isNull();
        assertThat(output.getAll().lines().anyMatch(l -> l.contains("ERROR") && l.contains(dep.id().toString())
                && l.contains("DEBIT_TIMEOUT"))).isTrue();

        // nothing more ever happens
        advanceAndScan(Duration.ofHours(10));
        assertThat(debitCommands(dep.id())).isEqualTo(4);

        // the published messages: same operationId and payload, new messageId, same correlationId, no credit
        List<ConsumerRecord<String, String>> debits = settledRecords(commands, dep, "DebitAccount.v1");
        assertThat(debits).hasSize(4);
        Map<String, Object> first = json(debits.getFirst().value());
        for (ConsumerRecord<String, String> debit : debits) {
            assertThat(json(debit.value())).isEqualTo(first);
            assertEnvelope(debit, "DebitAccount.v1", dep.corr(), null, REPLIES);
        }
        assertThat(debits.stream().map(FixedDepositsIntegrationTestSupport::messageId).distinct()).hasSize(4);
        assertThat(first.get("operationId")).isEqualTo(op(dep.id(), "debit").toString());
        assertThat(settledRecords(commands, dep, "CreditAccount.v1")).isEmpty();
    }

    // AC-010-08, D-008-02: a reply for a deposit that gave up changes nothing (ERROR log)
    @Test
    void replyAfterGivingUp_changesNothingAndIsLoggedAsError(CapturedOutput output) throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Dep dep = newDeposit(commands);
        jdbc.update("update fixed_deposit set step_attempts = 4 where id = ?", dep.id());
        advanceAndScan(FIRST);
        assertThat(status(dep.id())).isEqualTo("REQUIRES_ATTENTION");

        int logBefore = output.getAll().length();
        replyAndAwait(dep, "AccountDebited", "debit", null);

        assertThat(status(dep.id())).isEqualTo("REQUIRES_ATTENTION");
        assertThat(attentionReason(dep.id())).isEqualTo("DEBIT_TIMEOUT");
        assertThat(detail(dep).get("constitutedAt")).isNull();
        assertThat(settledRecords(commands, dep, "CreditAccount.v1")).isEmpty();
        assertThat(output.getAll().substring(logBefore).lines().anyMatch(l -> l.contains("ERROR")
                && l.contains(dep.id().toString()))).as("late reply logged at ERROR").isTrue();
    }

    // AC-010-08: MATURING re-sends the same payout, then PAYOUT_TIMEOUT
    @Test
    void maturingWithoutReply_resendsTheSamePayoutWithBackoff_thenRequiresAttentionPayoutTimeout(
            CapturedOutput output) throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Dep dep = newDeposit(commands);
        toMaturing(commands, dep);
        assertThat(stepAttempts(dep.id())).isEqualTo(1);

        advanceAndScan(Duration.ofMillis(9_999));
        assertThat(payoutCommands(dep.id())).isEqualTo(1);
        advanceAndScan(Duration.ofMillis(1));
        assertThat(payoutCommands(dep.id())).isEqualTo(2);
        advanceAndScan(Duration.ofSeconds(19));
        assertThat(payoutCommands(dep.id())).isEqualTo(2);
        advanceAndScan(Duration.ofSeconds(1));
        assertThat(payoutCommands(dep.id())).isEqualTo(3);
        advanceAndScan(Duration.ofSeconds(30));
        assertThat(payoutCommands(dep.id())).isEqualTo(4);
        assertThat(status(dep.id())).isEqualTo("MATURING");
        advanceAndScan(Duration.ofSeconds(30));

        assertThat(status(dep.id())).isEqualTo("REQUIRES_ATTENTION");
        assertThat(attentionReason(dep.id())).isEqualTo("PAYOUT_TIMEOUT");
        assertThat(payoutCommands(dep.id())).isEqualTo(4);
        assertThat(output.getAll().lines().anyMatch(l -> l.contains("ERROR") && l.contains(dep.id().toString())
                && l.contains("PAYOUT_TIMEOUT"))).isTrue();

        List<ConsumerRecord<String, String>> credits = settledRecords(commands, dep, "CreditAccount.v1");
        assertThat(credits).hasSize(4);
        for (ConsumerRecord<String, String> credit : credits) {
            assertThat(json(credit.value())).isEqualTo(json(credits.getFirst().value()));
            assertEnvelope(credit, "CreditAccount.v1", dep.corr(), null, REPLIES);
        }
        assertThat(json(credits.getFirst().value()).get("amount")).isEqualTo("102383.56");
        assertThat(credits.stream().map(FixedDepositsIntegrationTestSupport::messageId).distinct()).hasSize(4);
        // a payout reply after giving up changes nothing
        replyAndAwait(dep, "AccountCredited", "payout", null);
        assertThat(status(dep.id())).isEqualTo("REQUIRES_ATTENTION");
        assertThat(detail(dep).get("paidAt")).isNull();
    }

    // AC-010-08: ACTIVE waits for time, not for a reply: it never times out
    @Test
    void activeDeposit_neverTimesOut() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Dep dep = newDeposit(commands);
        toActive(dep);

        advanceAndScan(Duration.ofDays(3650));

        assertThat(status(dep.id())).isEqualTo("ACTIVE");
        assertThat(attentionReason(dep.id())).isNull();
        assertThat(debitCommands(dep.id())).isEqualTo(1);
        assertThat(payoutCommands(dep.id())).isZero();
    }

    // AC-010-08: the timeout never decides an outcome; the late reply to a re-sent debit still applies
    @Test
    void replyAfterAResend_appliesOnce_andTheDuplicateReplyOfTheOtherSendChangesNothing() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Dep dep = newDeposit(commands);
        advanceAndScan(FIRST);
        assertThat(debitCommands(dep.id())).isEqualTo(2);

        // accounts-service answers both sends (the second one is a repeated reply)
        replyAndAwait(dep, "AccountDebited", "debit", null);
        replyAndAwait(dep, "AccountDebited", "debit", null);

        assertThat(status(dep.id())).isEqualTo("ACTIVE");
        assertThat(nextTimeoutAt(dep.id())).isNull();
        advanceAndScan(Duration.ofMinutes(10));
        assertThat(debitCommands(dep.id())).isEqualTo(2);
        assertThat(settledRecords(commands, dep, "CreditAccount.v1")).isEmpty();
        assertNothingInDlt(dlt, dep);
    }

    // AC-010-08: the maturity job restarts the attempts of the payout step from 1
    @Test
    void maturity_startsThePayoutStepWithOneAttemptAndTheFirstTimeout() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Dep dep = newDeposit(commands);
        toMaturing(commands, dep);

        assertThat(stepAttempts(dep.id())).isEqualTo(1);
        assertThat(nextTimeoutAt(dep.id())).isNotNull();
        advanceAndScan(Duration.ofMillis(9_999));
        assertThat(stepAttempts(dep.id())).isEqualTo(1);
        advanceAndScan(Duration.ofMillis(1));
        assertThat(stepAttempts(dep.id())).isEqualTo(2);
        assertThat(UUID.fromString(dep.id().toString())).isEqualTo(dep.id());
    }
}
