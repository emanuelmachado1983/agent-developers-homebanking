package com.homebanking.accounts.it;

import com.homebanking.testing.kafka.DeadLetterAssertions;
import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC-010 AC-010-13: the fixed deposit commands of fixed-deposits-service (D-003-06 and D-003-04 extended). */
class FixedDepositCommandsIntegrationTest extends AccountsIntegrationTestSupport {

    static final String FD_REPLIES = "fixed-deposits.replies";

    private String debit(String entryType, String replyTo, String key, UUID operation, UUID saga, String account,
                         UUID requestedBy, String amount) {
        String json = debitJson(operation, saga, account, requestedBy, amount, "ARS")
                .replaceFirst("\"entryType\":\"[A-Z_]+\"", "\"entryType\":\"" + entryType + "\"")
                .replace("\"description\":\"test debit\"", "\"description\":null");
        String messageId = UUID.randomUUID().toString();
        sendCommand(messageId, "DebitAccount.v1", key, json, replyTo, "corr-" + saga);
        return messageId;
    }

    private String credit(String entryType, String replyTo, String key, UUID operation, UUID saga, String account,
                          String amount) {
        String json = creditJson(operation, saga, account, amount, "ARS", entryType)
                .replace("\"description\":\"test credit\"", "\"description\":null");
        String messageId = UUID.randomUUID().toString();
        sendCommand(messageId, "CreditAccount.v1", key, json, replyTo, "corr-" + saga);
        return messageId;
    }

    // AC-010-13
    @Test
    void fixedDepositDebit_fromFixedDepositsReplies_appliesRecordsEntryAndRepliesThere() throws Exception {
        Fixture f = fundedAccount("1000.00");
        KafkaTestConsumer replies = consumer(FD_REPLIES);
        KafkaTestConsumer transferReplies = consumer(REPLIES);
        KafkaTestConsumer events = consumer(EVENTS);
        UUID operation = UUID.randomUUID();
        UUID saga = UUID.randomUUID();

        String messageId = debit("FIXED_DEPOSIT_DEBIT", FD_REPLIES, f.number(), operation, saga, f.number(), f.user(),
                "400.00");

        ConsumerRecord<String, String> reply = awaitRecords(replies, saga.toString(), 1).getFirst();
        Map<String, Object> payload = json(reply.value());
        assertThat(payload).containsOnlyKeys("operationId", "sagaId", "accountNumber", "amount", "balanceAfter");
        assertThat(payload.get("operationId")).isEqualTo(operation.toString());
        assertThat(payload.get("amount")).isEqualTo("400.00");
        assertThat(payload.get("balanceAfter")).isEqualTo("600.00");
        Map<String, String> headers = KafkaTestConsumer.headers(reply);
        assertThat(headers.get("messageType")).isEqualTo("AccountDebited.v1");
        assertThat(headers.get("causationId")).isEqualTo(messageId);
        assertThat(headers.get("correlationId")).isEqualTo("corr-" + saga);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("600.00");
        Map<String, Object> entry = jdbc.queryForMap("select amount, balance_after, reference from ledger_entry "
                + "where account_number = ? and entry_type = 'FIXED_DEPOSIT_DEBIT'", f.number());
        assertThat(entry.get("REFERENCE")).isEqualTo(saga.toString());
        assertThat((java.math.BigDecimal) entry.get("AMOUNT")).isEqualByComparingTo("400.00");

        List<ConsumerRecord<String, String>> recorded = awaitRecords(events, f.number(), 3);
        Map<String, Object> ledger = recorded.stream()
                .filter(r -> "LedgerEntryRecorded.v1".equals(KafkaTestConsumer.headers(r).get("messageType")))
                .map(r -> json(r.value()))
                .filter(p -> "FIXED_DEPOSIT_DEBIT".equals(p.get("entryType"))).findFirst().orElseThrow();
        assertThat(ledger.get("reference")).isEqualTo(saga.toString());
        assertThat(ledger.get("amount")).isEqualTo("400.00");
        assertThat(ledger.get("balanceAfter")).isEqualTo("600.00");
        assertThat(ledger.get("ownerId")).isEqualTo(f.user().toString());
        // nothing went to the transfers topic
        assertThat(transferReplies.drainToEnd()).noneMatch(r -> saga.toString().equals(r.key()));
    }

    // AC-010-13
    @Test
    void fixedDepositPayout_fromFixedDepositsReplies_appliesRecordsEntryAndRepliesThere() throws Exception {
        Fixture f = fundedAccount("600.00");
        KafkaTestConsumer replies = consumer(FD_REPLIES);
        KafkaTestConsumer events = consumer(EVENTS);
        UUID saga = UUID.randomUUID();

        String messageId = credit("FIXED_DEPOSIT_PAYOUT", FD_REPLIES, f.number(), UUID.randomUUID(), saga, f.number(),
                "410.50");

        ConsumerRecord<String, String> reply = awaitRecords(replies, saga.toString(), 1).getFirst();
        Map<String, Object> payload = json(reply.value());
        assertThat(payload).containsOnlyKeys("operationId", "sagaId", "accountNumber", "amount", "balanceAfter");
        assertThat(payload.get("amount")).isEqualTo("410.50");
        assertThat(payload.get("balanceAfter")).isEqualTo("1010.50");
        assertThat(KafkaTestConsumer.headers(reply).get("messageType")).isEqualTo("AccountCredited.v1");
        assertThat(KafkaTestConsumer.headers(reply).get("causationId")).isEqualTo(messageId);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("1010.50");
        assertThat(jdbc.queryForObject("select reference from ledger_entry where account_number = ? "
                + "and entry_type = 'FIXED_DEPOSIT_PAYOUT'", String.class, f.number())).isEqualTo(saga.toString());
        Map<String, Object> ledger = awaitRecords(events, f.number(), 3).stream()
                .filter(r -> "LedgerEntryRecorded.v1".equals(KafkaTestConsumer.headers(r).get("messageType")))
                .map(r -> json(r.value()))
                .filter(p -> "FIXED_DEPOSIT_PAYOUT".equals(p.get("entryType"))).findFirst().orElseThrow();
        assertThat(ledger.get("amount")).isEqualTo("410.50");
        assertThat(ledger.get("balanceAfter")).isEqualTo("1010.50");
    }

    // AC-010-13: a business rejection is a reply on fixed-deposits.replies, never a DLT record
    @Test
    void fixedDepositDebit_insufficientFundsAndOtherRejections_replyRejectedOnTheFixedDepositsTopic() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(FD_REPLIES);
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        UUID insufficient = UUID.randomUUID();
        UUID wrongOwner = UUID.randomUUID();
        UUID missing = UUID.randomUUID();

        debit("FIXED_DEPOSIT_DEBIT", FD_REPLIES, f.number(), UUID.randomUUID(), insufficient, f.number(), f.user(),
                "100.01");
        debit("FIXED_DEPOSIT_DEBIT", FD_REPLIES, f.number(), UUID.randomUUID(), wrongOwner, f.number(),
                UUID.randomUUID(), "10.00");
        debit("FIXED_DEPOSIT_DEBIT", FD_REPLIES, f.number(), UUID.randomUUID(), missing, "9999999999", f.user(),
                "10.00");

        for (Map.Entry<UUID, String> expected : Map.of(insufficient, "INSUFFICIENT_FUNDS",
                wrongOwner, "NOT_ACCOUNT_OWNER", missing, "ACCOUNT_NOT_FOUND").entrySet()) {
            ConsumerRecord<String, String> reply = awaitRecords(replies, expected.getKey().toString(), 1).getFirst();
            assertThat(KafkaTestConsumer.headers(reply).get("messageType")).isEqualTo("AccountDebitRejected.v1");
            assertThat(json(reply.value()).get("reason")).isEqualTo(expected.getValue());
        }
        assertThat(balanceOf(f.number())).isEqualByComparingTo("100.00");
        assertThat(dlt.drainToEnd()).noneMatch(r -> f.number().equals(r.key()));
    }

    // AC-010-13: the exact balance is debitable, as for any debit
    @Test
    void fixedDepositDebit_exactlyTheBalance_leavesZero() throws Exception {
        Fixture f = fundedAccount("250.00");
        KafkaTestConsumer replies = consumer(FD_REPLIES);
        UUID saga = UUID.randomUUID();

        debit("FIXED_DEPOSIT_DEBIT", FD_REPLIES, f.number(), UUID.randomUUID(), saga, f.number(), f.user(), "250.00");

        assertThat(json(awaitRecords(replies, saga.toString(), 1).getFirst().value()).get("balanceAfter"))
                .isEqualTo("0.00");
    }

    // AC-010-13: the same operationId in 3 messages applies once and replies each time with the same payload
    @Test
    void fixedDepositDebitAndPayout_sameOperationIdThreeTimes_applyOnceAndReplyTheSameEachTime() throws Exception {
        Fixture f = fundedAccount("1000.00");
        KafkaTestConsumer replies = consumer(FD_REPLIES);
        UUID debitOp = UUID.randomUUID();
        UUID debitSaga = UUID.randomUUID();
        UUID payoutOp = UUID.randomUUID();
        UUID payoutSaga = UUID.randomUUID();

        for (int i = 0; i < 3; i++) {
            debit("FIXED_DEPOSIT_DEBIT", FD_REPLIES, f.number(), debitOp, debitSaga, f.number(), f.user(), "300.00");
            credit("FIXED_DEPOSIT_PAYOUT", FD_REPLIES, f.number(), payoutOp, payoutSaga, f.number(), "50.00");
        }

        List<ConsumerRecord<String, String>> debitReplies = awaitRecords(replies, debitSaga.toString(), 3);
        List<ConsumerRecord<String, String>> payoutReplies = awaitRecords(replies, payoutSaga.toString(), 3);
        assertThat(debitReplies).extracting(r -> json(r.value())).allSatisfy(p ->
                assertThat(p).isEqualTo(json(debitReplies.getFirst().value())));
        assertThat(payoutReplies).extracting(r -> json(r.value())).allSatisfy(p ->
                assertThat(p).isEqualTo(json(payoutReplies.getFirst().value())));
        assertThat(balanceOf(f.number())).isEqualByComparingTo("750.00"); // 1000 - 300 + 50, once each
        assertThat(jdbc.queryForObject("select count(*) from ledger_entry where account_number = ? and entry_type "
                + "in ('FIXED_DEPOSIT_DEBIT','FIXED_DEPOSIT_PAYOUT')", Integer.class, f.number())).isEqualTo(2);
    }

    // AC-010-13: the maximum payout is applied (D-010-08), one cent more is an invalid message
    @Test
    void fixedDepositPayout_exactlyTheMaximumIsApplied_oneCentMoreGoesToTheDlt() throws Exception {
        Fixture f = fundedAccount("0");
        KafkaTestConsumer replies = consumer(FD_REPLIES);
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        UUID ok = UUID.randomUUID();
        UUID tooMuch = UUID.randomUUID();

        credit("FIXED_DEPOSIT_PAYOUT", FD_REPLIES, f.number(), UUID.randomUUID(), ok, f.number(), "1000000.00");
        assertThat(json(awaitRecords(replies, ok.toString(), 1).getFirst().value()).get("balanceAfter"))
                .isEqualTo("1000000.00");
        credit("FIXED_DEPOSIT_PAYOUT", FD_REPLIES, f.number(), UUID.randomUUID(), tooMuch, f.number(), "1000000.01");

        ConsumerRecord<String, String> dead = dlt.awaitRecord(f.number(), TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, COMMANDS, f.number(), dead);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("1000000.00");
        assertThat(replies.withKey(tooMuch.toString())).isEmpty();
    }

    // AC-010-13: wrong direction entry types still go to the DLT, no reply, no change
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"DEBIT_FIXED_DEPOSIT_PAYOUT", "CREDIT_FIXED_DEPOSIT_DEBIT"})
    void wrongDirectionFixedDepositEntryType_goesStraightToTheDlt_noReply_noChange(String scenario) throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(FD_REPLIES);
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        awaitOutboxDrained();
        UUID saga = UUID.randomUUID();

        if (scenario.startsWith("DEBIT")) {
            debit("FIXED_DEPOSIT_PAYOUT", FD_REPLIES, f.number(), UUID.randomUUID(), saga, f.number(), f.user(),
                    "10.00");
        } else {
            credit("FIXED_DEPOSIT_DEBIT", FD_REPLIES, f.number(), UUID.randomUUID(), saga, f.number(), "10.00");
        }

        ConsumerRecord<String, String> dead = dlt.awaitRecord(f.number(), TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, COMMANDS, f.number(), dead);
        awaitProcessedUpTo(consumer(REPLIES), f.number());
        assertThat(replies.withKey(saga.toString())).isEmpty();
        assertThat(balanceOf(f.number())).isEqualByComparingTo("100.00");
        assertThat(entryCount(f.number())).isEqualTo(1); // only the opening deposit
    }

    // AC-010-13: the other direction rules did not change (TRANSFER_* still fine, an unknown type still invalid)
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"FIXED_DEPOSIT", "FIXED_DEPOSIT_REFUND", "fixed_deposit_debit"})
    void unknownFixedDepositLikeEntryType_goesStraightToTheDlt(String entryType) throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(FD_REPLIES);
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        UUID saga = UUID.randomUUID();

        debit(entryType, FD_REPLIES, f.number(), UUID.randomUUID(), saga, f.number(), f.user(), "10.00");

        ConsumerRecord<String, String> dead = dlt.awaitRecord(f.number(), TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, COMMANDS, f.number(), dead);
        assertThat(replies.withKey(saga.toString())).isEmpty();
        assertThat(balanceOf(f.number())).isEqualByComparingTo("100.00");
    }

    // AC-010-13: replyTo allowlist = transfers.replies + fixed-deposits.replies; anything else is still DLT
    @ParameterizedTest(name = "replyTo={0}")
    @ValueSource(strings = {"fixed-deposits.replies-dlt", "fixed-deposits.events", "fixed-deposits.replies.other",
            "FIXED-DEPOSITS.REPLIES", "other.replies"})
    void fixedDepositCommand_withReplyToOutsideTheAllowlist_goesStraightToTheDlt_noReply_noChange(String replyTo)
            throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(FD_REPLIES);
        KafkaTestConsumer other = consumer("other.replies");
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        awaitOutboxDrained();
        UUID saga = UUID.randomUUID();

        debit("FIXED_DEPOSIT_DEBIT", replyTo, f.number(), UUID.randomUUID(), saga, f.number(), f.user(), "10.00");

        ConsumerRecord<String, String> dead = dlt.awaitRecord(f.number(), TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, COMMANDS, f.number(), dead);
        awaitProcessedUpTo(consumer(REPLIES), f.number());
        assertThat(replies.withKey(saga.toString())).isEmpty();
        assertThat(other.drainToEnd()).noneMatch(r -> saga.toString().equals(r.key()));
        assertThat(balanceOf(f.number())).isEqualByComparingTo("100.00");
    }

    // AC-010-13: transfers.replies is still allowed (the allowlist was extended, not replaced)
    @Test
    void transferCommands_stillReplyOnTransfersReplies() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(REPLIES);
        UUID saga = UUID.randomUUID();

        sendDebit(f.number(), UUID.randomUUID(), saga, f.number(), f.user(), "10.00", "ARS");

        assertThat(KafkaTestConsumer.headers(awaitRecords(replies, saga.toString(), 1).getFirst())
                .get("messageType")).isEqualTo("AccountDebited.v1");
    }

    // AC-010-13: the ledger shows the new entries through the REST statement like any other, reference = deposit id
    @Test
    void ledgerEndpoint_showsTheFixedDepositEntriesWithTheDepositIdAsReference() throws Exception {
        Fixture f = fundedAccount("1000.00");
        KafkaTestConsumer replies = consumer(FD_REPLIES);
        UUID saga = UUID.randomUUID();
        debit("FIXED_DEPOSIT_DEBIT", FD_REPLIES, f.number(), UUID.randomUUID(), saga, f.number(), f.user(), "100.00");
        awaitRecords(replies, saga.toString(), 1);
        credit("FIXED_DEPOSIT_PAYOUT", FD_REPLIES, f.number(), UUID.randomUUID(), saga, f.number(), "102.38");
        await().atMost(TIMEOUT).until(() -> balanceOf(f.number()).compareTo(new java.math.BigDecimal("1002.38")) == 0);

        var result = getJson("/api/accounts/" + f.number() + "/entries", f.user());

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        String text = result.getResponse().getContentAsString();
        assertThat(text).contains("FIXED_DEPOSIT_DEBIT").contains("FIXED_DEPOSIT_PAYOUT").contains(saga.toString());
    }

    private static org.awaitility.core.ConditionFactory await() {
        return org.awaitility.Awaitility.await();
    }
}
