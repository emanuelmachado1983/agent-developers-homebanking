package com.homebanking.accounts.it;

import com.homebanking.testing.kafka.DeadLetterAssertions;
import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** SPEC-003 Kafka consumers: AC-003-04, 08..11, 15, D-003-01, D-003-02, H-10 (end to end). */
class AccountCommandsIntegrationTest extends AccountsIntegrationTestSupport {

    private static final Pattern LOWERCASE_UUID =
            Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    // ------------------------------------------------------------------ AC-003-08

    // AC-003-08
    @Test
    void debit_ok_decreasesBalance_recordsTransferOutEntry_andRepliesWithBalanceAfter() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(REPLIES);
        KafkaTestConsumer events = consumer(EVENTS);
        UUID operation = UUID.randomUUID();
        UUID saga = UUID.randomUUID();

        String messageId = sendDebit(f.number(), operation, saga, f.number(), f.user(), "30.00", "ARS");

        ConsumerRecord<String, String> reply = awaitRecords(replies, saga.toString(), 1).getFirst();
        Map<String, Object> payload = json(reply.value());
        assertThat(payload).containsOnlyKeys("operationId", "sagaId", "accountNumber", "amount", "balanceAfter");
        assertThat(payload.get("operationId")).isEqualTo(operation.toString());
        assertThat(payload.get("sagaId")).isEqualTo(saga.toString());
        assertThat(payload.get("accountNumber")).isEqualTo(f.number());
        assertThat(payload.get("amount")).isEqualTo("30.00");
        assertThat(payload.get("balanceAfter")).isEqualTo("70.00");
        Map<String, String> headers = KafkaTestConsumer.headers(reply);
        assertThat(headers.get("messageType")).isEqualTo("AccountDebited.v1");
        assertThat(headers.get("messageId")).matches(LOWERCASE_UUID);
        assertThat(headers.get("correlationId")).isEqualTo("corr-" + saga);
        assertThat(headers.get("causationId")).isEqualTo(messageId);
        assertThat(Instant.parse(headers.get("occurredAt"))).isNotNull();
        assertThat(headers).doesNotContainKey("replyTo");

        assertThat(balanceOf(f.number())).isEqualByComparingTo("70.00");
        Map<String, Object> entry = jdbc.queryForMap(
                "select entry_type, amount, balance_after, reference from ledger_entry where account_number = ?"
                        + " and entry_type = 'TRANSFER_OUT'", f.number());
        assertThat(entry.get("REFERENCE")).as("reference = sagaId").isEqualTo(saga.toString());
        assertThat((java.math.BigDecimal) entry.get("AMOUNT")).isEqualByComparingTo("30.00");
        assertThat((java.math.BigDecimal) entry.get("BALANCE_AFTER")).isEqualByComparingTo("70.00");

        List<ConsumerRecord<String, String>> recorded = awaitRecords(events, f.number(), 3);
        Map<String, Object> ledger = recorded.stream()
                .filter(r -> "LedgerEntryRecorded.v1".equals(KafkaTestConsumer.headers(r).get("messageType")))
                .map(r -> json(r.value()))
                .filter(p -> "TRANSFER_OUT".equals(p.get("entryType"))).findFirst().orElseThrow();
        assertThat(ledger.get("reference")).isEqualTo(saga.toString());
        assertThat(ledger.get("amount")).isEqualTo("30.00");
        assertThat(ledger.get("balanceAfter")).isEqualTo("70.00");
        assertThat(ledger.get("currency")).isEqualTo("ARS");
        assertThat(ledger.get("ownerId")).isEqualTo(f.user().toString());
        assertThat(ledger.get("description")).isEqualTo("test debit");
    }

    @Test
    void debit_withNullRequestedBy_skipsOwnershipCheck_andRepliesToTheReplyToTopic() throws Exception {
        Fixture f = fundedAccount("50.00");
        KafkaTestConsumer custom = consumer(REPLIES);
        UUID saga = UUID.randomUUID();
        UUID operation = UUID.randomUUID();

        sendCommand(UUID.randomUUID().toString(), "DebitAccount.v1", f.number(),
                debitJson(operation, saga, f.number(), null, "50.00", "ARS"), REPLIES, "corr-x");

        ConsumerRecord<String, String> reply = awaitRecords(custom, saga.toString(), 1).getFirst();
        assertThat(KafkaTestConsumer.headers(reply).get("messageType")).isEqualTo("AccountDebited.v1");
        assertThat(json(reply.value()).get("balanceAfter")).isEqualTo("0.00");
        assertThat(balanceOf(f.number())).isEqualByComparingTo("0.00");
    }

    @Test
    void debit_exactlyTheBalance_succeeds_andOneCentMoreIsRejected() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(REPLIES);
        UUID tooMuch = UUID.randomUUID();
        UUID exact = UUID.randomUUID();

        sendDebit(f.number(), UUID.randomUUID(), tooMuch, f.number(), f.user(), "100.01", "ARS");
        sendDebit(f.number(), UUID.randomUUID(), exact, f.number(), f.user(), "100.00", "ARS");

        Map<String, Object> rejected = json(awaitRecords(replies, tooMuch.toString(), 1).getFirst().value());
        assertThat(rejected.get("reason")).isEqualTo("INSUFFICIENT_FUNDS");
        Map<String, Object> debited = json(awaitRecords(replies, exact.toString(), 1).getFirst().value());
        assertThat(debited.get("balanceAfter")).isEqualTo("0.00");
        assertThat(balanceOf(f.number())).isEqualByComparingTo("0.00");
    }

    // ------------------------------------------------------------------ AC-003-09

    // AC-003-09
    @Test
    void debit_insufficientFunds_repliesRejected_keepsBalance_neverReachesDlt() throws Exception {
        Fixture f = fundedAccount("10.00");
        assertDebitRejected(f, f.number(), f.user(), "10.01", "ARS", "INSUFFICIENT_FUNDS");
    }

    // AC-003-09
    @Test
    void debit_wrongOwner_repliesNotAccountOwner_keepsBalance_neverReachesDlt() throws Exception {
        Fixture f = fundedAccount("10.00");
        assertDebitRejected(f, f.number(), UUID.randomUUID(), "5.00", "ARS", "NOT_ACCOUNT_OWNER");
    }

    // AC-003-09
    @Test
    void debit_wrongCurrency_repliesCurrencyMismatch_keepsBalance_neverReachesDlt() throws Exception {
        Fixture f = fundedAccount("10.00");
        assertDebitRejected(f, f.number(), f.user(), "5.00", "USD", "CURRENCY_MISMATCH");
    }

    // AC-003-09
    @Test
    void debit_missingAccount_repliesAccountNotFound_neverReachesDlt() throws Exception {
        Fixture f = fundedAccount("10.00");
        assertDebitRejected(f, "9999999998", f.user(), "5.00", "ARS", "ACCOUNT_NOT_FOUND");
    }

    // AC-003-09: validation order account -> owner -> currency -> funds
    @Test
    void debit_validationOrder_ownerBeforeCurrencyBeforeFunds() throws Exception {
        Fixture f = fundedAccount("10.00");
        assertDebitRejected(f, f.number(), UUID.randomUUID(), "999.00", "USD", "NOT_ACCOUNT_OWNER");
        assertDebitRejected(f, f.number(), f.user(), "999.00", "USD", "CURRENCY_MISMATCH");
        assertDebitRejected(f, "9999999997", UUID.randomUUID(), "999.00", "USD", "ACCOUNT_NOT_FOUND");
    }

    /** Sends a debit that must be rejected: reply reason, nothing changed, nothing published, nothing in the DLT. */
    private void assertDebitRejected(Fixture f, String account, UUID requestedBy, String amount, String currency,
                                     String reason) throws Exception {
        KafkaTestConsumer replies = consumer(REPLIES);
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        awaitOutboxDrained();
        BigDecimalSnapshot before = snapshot(f.number());
        UUID saga = UUID.randomUUID();
        UUID operation = UUID.randomUUID();

        String messageId = sendDebit(f.number(), operation, saga, account, requestedBy, amount, currency);

        ConsumerRecord<String, String> reply = awaitRecords(replies, saga.toString(), 1).getFirst();
        Map<String, Object> payload = json(reply.value());
        assertThat(payload).containsOnlyKeys("operationId", "sagaId", "accountNumber", "reason");
        assertThat(payload.get("reason")).isEqualTo(reason);
        assertThat(payload.get("operationId")).isEqualTo(operation.toString());
        assertThat(payload.get("accountNumber")).isEqualTo(account);
        Map<String, String> headers = KafkaTestConsumer.headers(reply);
        assertThat(headers.get("messageType")).isEqualTo("AccountDebitRejected.v1");
        assertThat(headers.get("causationId")).isEqualTo(messageId);
        assertThat(headers.get("correlationId")).isEqualTo("corr-" + saga);

        assertThat(snapshot(f.number())).as("balance, entries and events unchanged").isEqualTo(before);
        awaitProcessedUpTo(replies, f.number());
        assertThat(dlt.drainToEnd()).as("a business rejection never reaches the DLT")
                .noneMatch(r -> f.number().equals(r.key()));
    }

    private record BigDecimalSnapshot(String balance, int entries, int ledgerEvents) {
    }

    private BigDecimalSnapshot snapshot(String number) {
        int ledgerRows = jdbc.queryForObject(
                "select count(*) from outbox_message where message_key = ? and message_type = 'LedgerEntryRecorded.v1'",
                Integer.class, number);
        return new BigDecimalSnapshot(balanceOf(number).toPlainString(), entryCount(number), ledgerRows);
    }

    // The rejection is stored with the operationId: the same reply again, even if funds arrive afterwards
    @Test
    void debit_rejectedOperationIdSentAgain_repliesTheSameRejection_evenAfterFundsArrive() throws Exception {
        Fixture f = fundedAccount("10.00");
        KafkaTestConsumer replies = consumer(REPLIES);
        UUID operation = UUID.randomUUID();
        UUID saga = UUID.randomUUID();
        sendDebit(f.number(), operation, saga, f.number(), f.user(), "50.00", "ARS");
        awaitRecords(replies, saga.toString(), 1);
        deposit(f.user(), f.number(), "1000.00");

        sendDebit(f.number(), operation, saga, f.number(), f.user(), "50.00", "ARS");

        List<ConsumerRecord<String, String>> all = awaitRecords(replies, saga.toString(), 2);
        assertThat(json(all.get(1).value())).isEqualTo(json(all.get(0).value()));
        assertThat(json(all.get(1).value()).get("reason")).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(balanceOf(f.number())).isEqualByComparingTo("1010.00");
    }

    // ------------------------------------------------------------------ AC-003-10 / D-003-01

    // AC-003-10 + D-003-01: 3 different messages (3 messageIds), same operationId
    @Test
    void debit_sameOperationIdIn3DifferentMessages_debitsOnce_andRepliesThreeTimesWithTheSamePayload() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(REPLIES);
        UUID operation = UUID.randomUUID();
        UUID saga = UUID.randomUUID();

        List<String> messageIds = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            messageIds.add(sendDebit(f.number(), operation, saga, f.number(), f.user(), "40.00", "ARS"));
        }

        List<ConsumerRecord<String, String>> all = awaitRecords(replies, saga.toString(), 3);
        awaitProcessedUpTo(replies, f.number());
        all = replies.withKey(saga.toString());
        assertThat(all).hasSize(3);
        Map<String, Object> first = json(all.get(0).value());
        assertThat(first.get("balanceAfter")).isEqualTo("60.00");
        assertThat(all).allSatisfy(r -> assertThat(json(r.value())).isEqualTo(first));
        assertThat(all).extracting(r -> KafkaTestConsumer.headers(r).get("messageId")).doesNotHaveDuplicates();
        assertThat(all).extracting(r -> KafkaTestConsumer.headers(r).get("messageType"))
                .containsOnly("AccountDebited.v1");
        assertThat(all).extracting(r -> KafkaTestConsumer.headers(r).get("causationId"))
                .containsExactlyInAnyOrderElementsOf(messageIds);

        assertThat(balanceOf(f.number())).as("debited once").isEqualByComparingTo("60.00");
        assertThat(jdbc.queryForObject("select count(*) from ledger_entry where account_number = ? and entry_type = "
                + "'TRANSFER_OUT'", Integer.class, f.number())).isEqualTo(1);
        awaitOutboxDrained();
        KafkaTestConsumer events = consumer(EVENTS);
        events.drainToEnd();
        assertThat(events.records().stream().filter(r -> f.number().equals(r.key()))
                .filter(r -> "LedgerEntryRecorded.v1".equals(KafkaTestConsumer.headers(r).get("messageType")))
                .map(r -> json(r.value()).get("entryType")))
                .as("one LedgerEntryRecorded for the debit").containsExactlyInAnyOrder("DEPOSIT", "TRANSFER_OUT");
    }

    // D-003-01: the same message (same messageId) redelivered is skipped, no reply
    @Test
    void debit_sameMessageRedelivered_isSkipped_noSecondReply_noSecondEffect() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(REPLIES);
        UUID operation = UUID.randomUUID();
        UUID saga = UUID.randomUUID();
        String messageId = UUID.randomUUID().toString();
        String json = debitJson(operation, saga, f.number(), f.user(), "25.00", "ARS");

        for (int i = 0; i < 3; i++) {
            sendCommand(messageId, "DebitAccount.v1", f.number(), json, REPLIES, "corr-" + saga);
        }
        awaitRecords(replies, saga.toString(), 1);
        awaitProcessedUpTo(replies, f.number());

        assertThat(replies.withKey(saga.toString())).as("redeliveries produce no reply").hasSize(1);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("75.00");
        assertThat(entryCount(f.number())).isEqualTo(2);
    }

    // D-003-01: same messageId but a different operationId is still the same message: skipped
    @Test
    void debit_sameMessageIdWithAnotherOperationId_isStillSkipped() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(REPLIES);
        String messageId = UUID.randomUUID().toString();
        UUID sagaA = UUID.randomUUID();
        UUID sagaB = UUID.randomUUID();

        sendCommand(messageId, "DebitAccount.v1", f.number(),
                debitJson(UUID.randomUUID(), sagaA, f.number(), f.user(), "10.00", "ARS"), REPLIES, "c1");
        awaitRecords(replies, sagaA.toString(), 1);
        sendCommand(messageId, "DebitAccount.v1", f.number(),
                debitJson(UUID.randomUUID(), sagaB, f.number(), f.user(), "10.00", "ARS"), REPLIES, "c2");
        awaitProcessedUpTo(replies, f.number());

        assertThat(replies.withKey(sagaB.toString())).isEmpty();
        assertThat(balanceOf(f.number())).isEqualByComparingTo("90.00");
    }

    // ------------------------------------------------------------------ AC-003-11

    // AC-003-11
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"TRANSFER_IN", "TRANSFER_REVERSAL"})
    void credit_ok_increasesBalance_recordsEntry_andRepliesWithBalanceAfter(String entryType) throws Exception {
        Fixture f = fundedAccount("10.00");
        KafkaTestConsumer replies = consumer(REPLIES);
        UUID operation = UUID.randomUUID();
        UUID saga = UUID.randomUUID();

        String messageId = sendCredit(f.number(), operation, saga, f.number(), "15.25", "ARS", entryType);

        ConsumerRecord<String, String> reply = awaitRecords(replies, saga.toString(), 1).getFirst();
        Map<String, Object> payload = json(reply.value());
        assertThat(payload).containsOnlyKeys("operationId", "sagaId", "accountNumber", "amount", "balanceAfter");
        assertThat(payload.get("amount")).isEqualTo("15.25");
        assertThat(payload.get("balanceAfter")).isEqualTo("25.25");
        assertThat(KafkaTestConsumer.headers(reply).get("messageType")).isEqualTo("AccountCredited.v1");
        assertThat(KafkaTestConsumer.headers(reply).get("causationId")).isEqualTo(messageId);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("25.25");
        Map<String, Object> entry = jdbc.queryForMap("select entry_type, reference from ledger_entry "
                + "where account_number = ? and entry_type = ?", f.number(), entryType);
        assertThat(entry.get("REFERENCE")).isEqualTo(saga.toString());
    }

    // AC-003-11
    @Test
    void credit_missingAccount_repliesAccountNotFound_neverReachesDlt() throws Exception {
        Fixture f = fundedAccount("10.00");
        assertCreditRejected(f, "9999999996", "5.00", "ARS", "ACCOUNT_NOT_FOUND");
    }

    // AC-003-11
    @Test
    void credit_wrongCurrency_repliesCurrencyMismatch_keepsBalance_neverReachesDlt() throws Exception {
        Fixture f = fundedAccount("10.00");
        assertCreditRejected(f, f.number(), "5.00", "USD", "CURRENCY_MISMATCH");
    }

    private void assertCreditRejected(Fixture f, String account, String amount, String currency, String reason)
            throws Exception {
        KafkaTestConsumer replies = consumer(REPLIES);
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        awaitOutboxDrained();
        BigDecimalSnapshot before = snapshot(f.number());
        UUID saga = UUID.randomUUID();
        UUID operation = UUID.randomUUID();

        String messageId = sendCredit(f.number(), operation, saga, account, amount, currency, "TRANSFER_IN");

        ConsumerRecord<String, String> reply = awaitRecords(replies, saga.toString(), 1).getFirst();
        Map<String, Object> payload = json(reply.value());
        assertThat(payload).containsOnlyKeys("operationId", "sagaId", "accountNumber", "reason");
        assertThat(payload.get("reason")).isEqualTo(reason);
        assertThat(KafkaTestConsumer.headers(reply).get("messageType")).isEqualTo("AccountCreditRejected.v1");
        assertThat(KafkaTestConsumer.headers(reply).get("causationId")).isEqualTo(messageId);
        assertThat(snapshot(f.number())).isEqualTo(before);
        awaitProcessedUpTo(replies, f.number());
        assertThat(dlt.drainToEnd()).noneMatch(r -> f.number().equals(r.key()));
    }

    // AC-003-11 (same as AC-003-10 for credits)
    @Test
    void credit_sameOperationIdIn3DifferentMessages_creditsOnce_andRepliesThreeTimesWithTheSamePayload()
            throws Exception {
        Fixture f = fundedAccount("10.00");
        KafkaTestConsumer replies = consumer(REPLIES);
        UUID operation = UUID.randomUUID();
        UUID saga = UUID.randomUUID();

        for (int i = 0; i < 3; i++) {
            sendCredit(f.number(), operation, saga, f.number(), "40.00", "ARS", "TRANSFER_IN");
        }
        awaitRecords(replies, saga.toString(), 3);
        awaitProcessedUpTo(replies, f.number());

        List<ConsumerRecord<String, String>> all = replies.withKey(saga.toString());
        assertThat(all).hasSize(3);
        Map<String, Object> first = json(all.get(0).value());
        assertThat(first.get("balanceAfter")).isEqualTo("50.00");
        assertThat(all).allSatisfy(r -> assertThat(json(r.value())).isEqualTo(first));
        assertThat(balanceOf(f.number())).as("credited once").isEqualByComparingTo("50.00");
        assertThat(entryCount(f.number())).isEqualTo(2);
    }

    // ------------------------------------------------------------------ D-003-02

    // D-003-02: business-invalid amount or unknown currency -> DLT without retries, no reply, nothing changes
    @ParameterizedTest(name = "[{index}] {0} {1}")
    @ValueSource(strings = {"0.00|ARS", "1000000.01|ARS", "5.00|EUR", "5.00|XXX"})
    void debit_businessInvalidAmountOrUnknownCurrency_goesStraightToDlt_noReply_noChange(String amountAndCurrency)
            throws Exception {
        String[] parts = amountAndCurrency.split("\\|");
        Fixture f = fundedAccount("10.00");
        awaitOutboxDrained();
        BigDecimalSnapshot before = snapshot(f.number());
        UUID saga = UUID.randomUUID();
        KafkaTestConsumer replies = consumer(REPLIES);

        assertDeadLetteredWithoutReply(f.number(), debitJson(UUID.randomUUID(), saga, f.number(), f.user(), parts[0],
                parts[1]), replies, saga);

        assertThat(snapshot(f.number())).isEqualTo(before);
    }

    // D-003-02 (credit side)
    @ParameterizedTest(name = "[{index}] {0}")
    @ValueSource(strings = {"0.00|ARS", "1000000.01|ARS", "5.00|EUR"})
    void credit_businessInvalidAmountOrUnknownCurrency_goesStraightToDlt_noReply_noChange(String amountAndCurrency)
            throws Exception {
        String[] parts = amountAndCurrency.split("\\|");
        Fixture f = fundedAccount("10.00");
        awaitOutboxDrained();
        BigDecimalSnapshot before = snapshot(f.number());
        UUID saga = UUID.randomUUID();
        KafkaTestConsumer replies = consumer(REPLIES);

        assertDeadLetteredWithoutReply(f.number(), creditJson(UUID.randomUUID(), saga, f.number(), parts[0],
                parts[1], "TRANSFER_IN"), replies, saga);

        assertThat(snapshot(f.number())).isEqualTo(before);
    }

    // D-003-04: a replyTo that is not in the allowlist (or is missing/blank) -> DLT, no retries, no reply, no change
    @ParameterizedTest(name = "[{index}] replyTo=''{0}''")
    @ValueSource(strings = {"other.replies", "accounts.events", "accounts.commands", "users.events", "", "   ",
            "<missing>"})
    void command_withReplyToNotAllowed_goesStraightToDlt_noReply_noChange(String replyTo) throws Exception {
        for (boolean debit : new boolean[]{true, false}) {
            Fixture f = fundedAccount("10.00");
            awaitOutboxDrained();
            BigDecimalSnapshot before = snapshot(f.number());
            UUID saga = UUID.randomUUID();
            KafkaTestConsumer replies = consumer(REPLIES);
            KafkaTestConsumer other = consumer("other.replies");
            KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
            String key = f.number();
            String type = debit ? "DebitAccount.v1" : "CreditAccount.v1";
            String json = debit ? debitJson(UUID.randomUUID(), saga, f.number(), f.user(), "1.00", "ARS")
                    : creditJson(UUID.randomUUID(), saga, f.number(), "1.00", "ARS", "TRANSFER_IN");
            boolean missing = replyTo.equals("<missing>");
            Map<String, String> headers = KafkaTestProducer.commandEnvelope(UUID.randomUUID().toString(), type,
                    "corr-reply", missing ? REPLIES : replyTo);
            if (missing) {
                headers.remove("replyTo");
            }
            KafkaTestProducer.send(broker, COMMANDS, key, json, headers);

            ConsumerRecord<String, String> dead = dlt.awaitRecord(key, TIMEOUT);
            DeadLetterAssertions.assertReachedDltWithoutRetries(broker, COMMANDS, key, dead);
            awaitProcessedUpTo(replies, key);
            assertThat(replies.withKey(saga.toString())).as("no reply").isEmpty();
            assertThat(other.drainToEnd()).as("nothing sent to the forbidden topic")
                    .noneMatch(r -> saga.toString().equals(r.key()));
            assertThat(snapshot(f.number())).isEqualTo(before);
        }
    }

    // D-003-05 / D-003-06: commands invalid for their direction -> DLT, no reply, no change
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "DEBIT_entryType_WITHDRAWAL", "DEBIT_entryType_DEPOSIT", "DEBIT_entryType_TRANSFER_IN",
            "DEBIT_entryType_TRANSFER_REVERSAL", "CREDIT_entryType_DEPOSIT", "CREDIT_entryType_WITHDRAWAL",
            "CREDIT_entryType_TRANSFER_OUT", "DEBIT_description_141_chars", "CREDIT_description_141_chars",
            "DEBIT_operationId_used_by_credit", "CREDIT_operationId_used_by_debit"})
    void command_invalidForTheDirection_goesStraightToDlt_noReply_noChange(String scenario) throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(REPLIES);
        UUID operation = UUID.randomUUID();
        boolean debit = scenario.startsWith("DEBIT");
        if (scenario.endsWith("used_by_credit")) {
            UUID firstSaga = UUID.randomUUID();
            sendCredit(f.number(), operation, firstSaga, f.number(), "5.00", "ARS", "TRANSFER_IN");
            awaitRecords(replies, firstSaga.toString(), 1);
        } else if (scenario.endsWith("used_by_debit")) {
            UUID firstSaga = UUID.randomUUID();
            sendDebit(f.number(), operation, firstSaga, f.number(), f.user(), "5.00", "ARS");
            awaitRecords(replies, firstSaga.toString(), 1);
        }
        awaitOutboxDrained();
        BigDecimalSnapshot before = snapshot(f.number());
        UUID saga = UUID.randomUUID();
        String json = debit ? debitJson(operation, saga, f.number(), f.user(), "1.00", "ARS")
                : creditJson(operation, saga, f.number(), "1.00", "ARS", "TRANSFER_IN");
        if (scenario.contains("_entryType_")) {
            String type = scenario.substring(scenario.lastIndexOf("entryType_") + "entryType_".length());
            json = json.replaceFirst("\"entryType\":\"[A-Z_]+\"", "\"entryType\":\"" + type + "\"");
        }
        if (scenario.contains("141_chars")) {
            json = json.replaceFirst("\"description\":\"[^\"]*\"", "\"description\":\"" + "x".repeat(141) + "\"");
        }

        assertDeadLetteredWithoutReply(f.number(), json, replies, saga);

        assertThat(snapshot(f.number())).isEqualTo(before);
    }

    // D-003-05: a description of exactly 140 characters is valid
    @Test
    void debit_descriptionOf140Chars_isApplied() throws Exception {
        Fixture f = fundedAccount("10.00");
        KafkaTestConsumer replies = consumer(REPLIES);
        UUID saga = UUID.randomUUID();
        String json = debitJson(UUID.randomUUID(), saga, f.number(), f.user(), "1.00", "ARS")
                .replaceFirst("\"description\":\"[^\"]*\"", "\"description\":\"" + "x".repeat(140) + "\"");
        sendCommand(UUID.randomUUID().toString(), "DebitAccount.v1", f.number(), json, REPLIES, "c");
        assertThat(KafkaTestConsumer.headers(awaitRecords(replies, saga.toString(), 1).getFirst()).get("messageType"))
                .isEqualTo("AccountDebited.v1");
    }

    // D-003-02: the maximum itself is valid
    @Test
    void credit_exactlyTheMaximum_isApplied() throws Exception {
        Fixture f = fundedAccount("0");
        KafkaTestConsumer replies = consumer(REPLIES);
        UUID saga = UUID.randomUUID();

        sendCredit(f.number(), UUID.randomUUID(), saga, f.number(), "1000000.00", "ARS", "TRANSFER_IN");

        assertThat(json(awaitRecords(replies, saga.toString(), 1).getFirst().value()).get("balanceAfter"))
                .isEqualTo("1000000.00");
    }

    private void assertDeadLetteredWithoutReply(String key, String json, KafkaTestConsumer replies, UUID saga) {
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        String type = json.contains("\"requestedBy\"") ? "DebitAccount.v1" : "CreditAccount.v1";
        String messageId = UUID.randomUUID().toString();
        sendCommand(messageId, type, key, json, REPLIES, "corr-dlt");
        ConsumerRecord<String, String> dead = dlt.awaitRecord(key, TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, COMMANDS, key, dead);
        assertThat(KafkaTestConsumer.headers(dead).get("messageId")).isEqualTo(messageId);
        awaitProcessedUpTo(replies, key);
        assertThat(replies.withKey(saga.toString())).as("no reply for an invalid message").isEmpty();
    }

    // ------------------------------------------------------------------ AC-003-15

    // AC-003-15
    @Test
    void poisonMessage_notJson_endsInCommandsDlt_withoutRetries() throws Exception {
        Fixture f = fundedAccount("10.00");
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);

        KafkaTestProducer.send(broker, COMMANDS, f.number(), "{{{ this is not json".getBytes(StandardCharsets.UTF_8),
                KafkaTestProducer.commandEnvelope(UUID.randomUUID().toString(), "DebitAccount.v1", "corr-poison",
                        REPLIES));

        ConsumerRecord<String, String> dead = dlt.awaitRecord(f.number(), TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, COMMANDS, f.number(), dead);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("10.00");
    }

    // AC-003-15: command without replyTo, amount as JSON number, missing required field, unknown type,
    // tombstone, invalid messageId -> DLT
    @Test
    void invalidCommands_endInCommandsDlt_withoutRetries_noReply_noChange() throws Exception {
        Fixture f = fundedAccount("10.00");
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        KafkaTestConsumer replies = consumer(REPLIES);
        UUID saga = UUID.randomUUID();
        String valid = debitJson(UUID.randomUUID(), saga, f.number(), f.user(), "1.00", "ARS");
        String amountAsNumber = valid.replace("\"amount\":\"1.00\"", "\"amount\":1.00");
        String missingOperation = valid.replaceFirst("\"operationId\":\"[^\"]+\",", "");
        String nullAccount = valid.replace("\"accountNumber\":\"" + f.number() + "\"", "\"accountNumber\":null");

        List<String> keys = new ArrayList<>();
        keys.add(sendRaw(f, valid, "DebitAccount.v1", false));              // no replyTo
        keys.add(sendRaw(f, amountAsNumber, "DebitAccount.v1", true));
        keys.add(sendRaw(f, missingOperation, "DebitAccount.v1", true));
        keys.add(sendRaw(f, nullAccount, "DebitAccount.v1", true));
        keys.add(sendRaw(f, valid, "SomethingElse.v1", true));
        keys.add(sendTombstone());
        keys.add(sendRaw(f, valid, "DebitAccount.v1", true, "not-a-uuid"));

        for (String key : keys) {
            ConsumerRecord<String, String> dead = dlt.awaitRecord(key, TIMEOUT);
            DeadLetterAssertions.assertReachedDltWithoutRetries(broker, COMMANDS, key, dead);
        }
        awaitProcessedUpTo(replies, f.number());
        assertThat(replies.withKey(saga.toString())).as("no reply to invalid messages").isEmpty();
        assertThat(balanceOf(f.number())).isEqualByComparingTo("10.00");
        assertThat(entryCount(f.number())).isEqualTo(1);
    }

    private String sendRaw(Fixture f, String json, String type, boolean withReplyTo) {
        return sendRaw(f, json, type, withReplyTo, UUID.randomUUID().toString());
    }

    private String sendRaw(Fixture f, String json, String type, boolean withReplyTo, String messageId) {
        String key = f.number() + "-" + UUID.randomUUID();
        Map<String, String> headers = KafkaTestProducer.commandEnvelope(messageId, type, "corr-bad", REPLIES);
        if (!withReplyTo) {
            headers.remove("replyTo");
        }
        KafkaTestProducer.send(broker, COMMANDS, key, json, headers);
        return key;
    }

    private String sendTombstone() {
        String key = "tombstone-" + UUID.randomUUID();
        KafkaTestProducer.send(broker, COMMANDS, key, (String) null,
                KafkaTestProducer.commandEnvelope(UUID.randomUUID().toString(), "DebitAccount.v1", "c", REPLIES));
        return key;
    }

    // ------------------------------------------------------------------ AC-003-04

    // AC-003-04
    @Test
    void userRegistered_createsDefaultArsSavingsAccount_andTheSameEventTwiceCreatesOnlyOne() throws Exception {
        UUID user = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        String messageId = UUID.randomUUID().toString();
        String event = userRegistered(user);

        sendUserRegistered(user, messageId, event);
        sendUserRegistered(user, messageId, event);                       // same message redelivered
        sendUserRegistered(user, UUID.randomUUID().toString(), event);    // same fact, new message
        sendUserRegistered(other, UUID.randomUUID().toString(), userRegistered(other)); // barrier (same topic, later)

        await().atMost(TIMEOUT).until(() -> getList(other).size() == 1);
        await().atMost(TIMEOUT).until(() -> !getList(user).isEmpty());
        List<Map<String, Object>> accounts = getList(user);
        assertThat(accounts).hasSize(1);
        assertThat(accounts.getFirst().get("type")).isEqualTo("CAJA_AHORRO");
        assertThat(accounts.getFirst().get("currency")).isEqualTo("ARS");
        assertThat(accounts.getFirst().get("balance")).isEqualTo("0.00");

        awaitOutboxDrained();
        KafkaTestConsumer events = consumer(EVENTS);
        events.drainToEnd();
        List<Map<String, Object>> opened = events.records().stream()
                .filter(r -> "AccountOpened.v1".equals(KafkaTestConsumer.headers(r).get("messageType")))
                .map(r -> json(r.value()))
                .filter(p -> user.toString().equals(p.get("ownerId"))).toList();
        assertThat(opened).as("exactly one AccountOpened for the user").hasSize(1);
        assertThat(opened.getFirst().get("accountNumber")).isEqualTo(accounts.getFirst().get("accountNumber"));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> getList(UUID user) throws Exception {
        return JSON.readValue(getJson("/api/accounts", user).getResponse().getContentAsString(), List.class);
    }

    static String userRegistered(UUID user) {
        return "{\"userId\":\"" + user + "\",\"email\":\"someone-" + user + "@example.com\","
                + "\"fullName\":\"Some One\",\"registeredAt\":\"2026-12-08T10:00:00Z\"}";
    }

    void sendUserRegistered(UUID user, String messageId, String json) {
        KafkaTestProducer.send(broker, USERS, user.toString(), json,
                KafkaTestProducer.envelope(messageId, "UserRegistered.v1", "corr-user-" + user));
    }

    // ------------------------------------------------------------------ H-10 end to end

    // H-10: an uppercase messageId is accepted, deduplicated against its lowercase form, and produced messages carry
    // the lowercase id as causationId
    @Test
    void upperCaseMessageId_isAccepted_andDeduplicatedAgainstItsLowerCaseForm() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(REPLIES);
        String lower = UUID.randomUUID().toString();
        String upper = lower.toUpperCase();
        UUID sagaA = UUID.randomUUID();
        UUID sagaB = UUID.randomUUID();
        UUID sagaC = UUID.randomUUID();

        sendCommand(upper, "DebitAccount.v1", f.number(),
                debitJson(UUID.randomUUID(), sagaA, f.number(), f.user(), "10.00", "ARS"), REPLIES, "c-upper");
        ConsumerRecord<String, String> reply = awaitRecords(replies, sagaA.toString(), 1).getFirst();
        assertThat(KafkaTestConsumer.headers(reply).get("causationId")).isEqualTo(lower);

        sendCommand(lower, "DebitAccount.v1", f.number(),
                debitJson(UUID.randomUUID(), sagaB, f.number(), f.user(), "10.00", "ARS"), REPLIES, "c-lower");
        sendCommand(UUID.randomUUID().toString(), "DebitAccount.v1", f.number(),
                debitJson(UUID.randomUUID(), sagaC, f.number(), f.user(), "10.00", "ARS"), REPLIES, "c-other");
        awaitRecords(replies, sagaC.toString(), 1);

        assertThat(replies.withKey(sagaB.toString())).as("same UUID in another case = same message: skipped")
                .isEmpty();
        assertThat(balanceOf(f.number())).isEqualByComparingTo("80.00");
        assertThat(jdbc.queryForList("select message_id from processed_message", String.class))
                .as("stored in lowercase").contains(lower).doesNotContain(upper);
        assertThat(Set.copyOf(replies.records().stream().map(r -> KafkaTestConsumer.headers(r).get("messageId"))
                .toList())).allMatch(id -> LOWERCASE_UUID.matcher(id).matches());
    }

    // H-10 (first delivery lowercase, redelivery uppercase)
    @Test
    void lowerCaseThenUpperCaseMessageId_isTheSameMessage() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(REPLIES);
        String lower = UUID.randomUUID().toString();
        UUID sagaA = UUID.randomUUID();
        UUID sagaB = UUID.randomUUID();
        sendCommand(lower, "DebitAccount.v1", f.number(),
                debitJson(UUID.randomUUID(), sagaA, f.number(), f.user(), "10.00", "ARS"), REPLIES, "c1");
        awaitRecords(replies, sagaA.toString(), 1);

        sendCommand(lower.toUpperCase(), "DebitAccount.v1", f.number(),
                debitJson(UUID.randomUUID(), sagaB, f.number(), f.user(), "10.00", "ARS"), REPLIES, "c2");
        awaitProcessedUpTo(replies, f.number());

        assertThat(replies.withKey(sagaB.toString())).isEmpty();
        assertThat(balanceOf(f.number())).isEqualByComparingTo("90.00");
    }
}
