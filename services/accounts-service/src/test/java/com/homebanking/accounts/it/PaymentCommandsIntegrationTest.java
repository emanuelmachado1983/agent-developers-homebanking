package com.homebanking.accounts.it;

import com.homebanking.testing.kafka.DeadLetterAssertions;
import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC-012 AC-012-11: the payment debit of payments-service (D-003-06 and D-003-04 extended). */
class PaymentCommandsIntegrationTest extends AccountsIntegrationTestSupport {

    static final String PAYMENT_REPLIES = "payments.replies";

    private String debit(String entryType, String replyTo, UUID operation, UUID saga, String account, UUID requestedBy,
                         String amount, String description) {
        String json = debitJson(operation, saga, account, requestedBy, amount, "ARS")
                .replaceFirst("\"entryType\":\"[A-Z_]+\"", "\"entryType\":\"" + entryType + "\"")
                .replace("\"description\":\"test debit\"", "\"description\":\"" + description + "\"");
        String messageId = UUID.randomUUID().toString();
        sendCommand(messageId, "DebitAccount.v1", account, json, replyTo, "corr-" + saga);
        return messageId;
    }

    // AC-012-11
    @Test
    void paymentDebit_fromPaymentsReplies_appliesRecordsEntryWithDescriptionAndReferenceAndRepliesThere()
            throws Exception {
        Fixture f = fundedAccount("1000.00");
        KafkaTestConsumer replies = consumer(PAYMENT_REPLIES);
        KafkaTestConsumer transferReplies = consumer(REPLIES);
        KafkaTestConsumer events = consumer(EVENTS);
        UUID operation = UUID.randomUUID();
        UUID saga = UUID.randomUUID();

        String messageId = debit("PAYMENT_DEBIT", PAYMENT_REPLIES, operation, saga, f.number(), f.user(), "400.00",
                "Northern Electric 00123456");

        ConsumerRecord<String, String> reply = awaitRecords(replies, saga.toString(), 1).getFirst();
        Map<String, Object> payload = json(reply.value());
        assertThat(payload).containsOnlyKeys("operationId", "sagaId", "accountNumber", "amount", "balanceAfter");
        assertThat(payload.get("operationId")).isEqualTo(operation.toString());
        assertThat(payload.get("balanceAfter")).isEqualTo("600.00");
        Map<String, String> headers = KafkaTestConsumer.headers(reply);
        assertThat(headers.get("messageType")).isEqualTo("AccountDebited.v1");
        assertThat(headers.get("causationId")).isEqualTo(messageId);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("600.00");
        Map<String, Object> entry = jdbc.queryForMap("select description, reference from ledger_entry "
                + "where account_number = ? and entry_type = 'PAYMENT_DEBIT'", f.number());
        assertThat(entry.get("REFERENCE")).isEqualTo(saga.toString());
        assertThat(entry.get("DESCRIPTION")).isEqualTo("Northern Electric 00123456");
        Map<String, Object> ledger = awaitRecords(events, f.number(), 3).stream()
                .filter(r -> "LedgerEntryRecorded.v1".equals(KafkaTestConsumer.headers(r).get("messageType")))
                .map(r -> json(r.value()))
                .filter(p -> "PAYMENT_DEBIT".equals(p.get("entryType"))).findFirst().orElseThrow();
        assertThat(ledger.get("reference")).isEqualTo(saga.toString());
        assertThat(ledger.get("description")).isEqualTo("Northern Electric 00123456");
        assertThat(transferReplies.drainToEnd()).noneMatch(r -> saga.toString().equals(r.key()));
    }

    // AC-012-11: same operationId twice -> applied once, the reply is repeated
    @Test
    void paymentDebit_sameOperationIdTwice_isAppliedOnce() throws Exception {
        Fixture f = fundedAccount("1000.00");
        KafkaTestConsumer replies = consumer(PAYMENT_REPLIES);
        UUID operation = UUID.randomUUID();
        UUID saga = UUID.randomUUID();

        debit("PAYMENT_DEBIT", PAYMENT_REPLIES, operation, saga, f.number(), f.user(), "100.00", "Metro Gas 1");
        debit("PAYMENT_DEBIT", PAYMENT_REPLIES, operation, saga, f.number(), f.user(), "100.00", "Metro Gas 1");

        assertThat(awaitRecords(replies, saga.toString(), 2)).hasSize(2);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("900.00");
    }

    // AC-012-11: business rejections are replies on payments.replies
    @Test
    void paymentDebit_rejections_replyRejectedOnThePaymentsTopic() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(PAYMENT_REPLIES);
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        UUID insufficient = UUID.randomUUID();
        UUID wrongOwner = UUID.randomUUID();
        UUID missing = UUID.randomUUID();

        debit("PAYMENT_DEBIT", PAYMENT_REPLIES, UUID.randomUUID(), insufficient, f.number(), f.user(), "100.01", "x");
        debit("PAYMENT_DEBIT", PAYMENT_REPLIES, UUID.randomUUID(), wrongOwner, f.number(), UUID.randomUUID(),
                "10.00", "x");
        debit("PAYMENT_DEBIT", PAYMENT_REPLIES, UUID.randomUUID(), missing, "9999999999", f.user(), "10.00", "x");

        for (Map.Entry<UUID, String> expected : Map.of(insufficient, "INSUFFICIENT_FUNDS",
                wrongOwner, "NOT_ACCOUNT_OWNER", missing, "ACCOUNT_NOT_FOUND").entrySet()) {
            ConsumerRecord<String, String> reply = awaitRecords(replies, expected.getKey().toString(), 1).getFirst();
            assertThat(KafkaTestConsumer.headers(reply).get("messageType")).isEqualTo("AccountDebitRejected.v1");
            assertThat(json(reply.value()).get("reason")).isEqualTo(expected.getValue());
        }
        assertThat(balanceOf(f.number())).isEqualByComparingTo("100.00");
        assertThat(dlt.drainToEnd()).noneMatch(r -> f.number().equals(r.key()));
    }

    // AC-012-11: a CreditAccount with PAYMENT_DEBIT is an invalid message
    @Test
    void creditAccount_withPaymentDebit_goesStraightToTheDlt() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(PAYMENT_REPLIES);
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        UUID saga = UUID.randomUUID();
        String json = creditJson(UUID.randomUUID(), saga, f.number(), "10.00", "ARS", "PAYMENT_DEBIT");
        sendCommand(UUID.randomUUID().toString(), "CreditAccount.v1", f.number(), json, PAYMENT_REPLIES,
                "corr-" + saga);

        ConsumerRecord<String, String> dead = dlt.awaitRecord(f.number(), TIMEOUT);

        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, COMMANDS, f.number(), dead);
        assertThat(replies.withKey(saga.toString())).isEmpty();
        assertThat(balanceOf(f.number())).isEqualByComparingTo("100.00");
    }

    // AC-012-11: unknown reply topics are still invalid messages (the allowlist has three entries)
    @ParameterizedTest(name = "replyTo={0}")
    @ValueSource(strings = {"payments.replies-dlt", "payments.events", "payments.replies.other", "PAYMENTS.REPLIES",
            "other.replies"})
    void paymentDebit_withReplyToOutsideTheAllowlist_goesStraightToTheDlt_noReply_noChange(String replyTo)
            throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(PAYMENT_REPLIES);
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        awaitOutboxDrained();
        UUID saga = UUID.randomUUID();

        debit("PAYMENT_DEBIT", replyTo, UUID.randomUUID(), saga, f.number(), f.user(), "10.00", "x");

        ConsumerRecord<String, String> dead = dlt.awaitRecord(f.number(), TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, COMMANDS, f.number(), dead);
        assertThat(replies.withKey(saga.toString())).isEmpty();
        assertThat(balanceOf(f.number())).isEqualByComparingTo("100.00");
    }

    // AC-012-11: the ledger shows the new entry through the REST statement, reference = payment id
    @Test
    void ledgerEndpoint_showsThePaymentEntryWithThePaymentIdAsReference() throws Exception {
        Fixture f = fundedAccount("1000.00");
        KafkaTestConsumer replies = consumer(PAYMENT_REPLIES);
        UUID saga = UUID.randomUUID();
        debit("PAYMENT_DEBIT", PAYMENT_REPLIES, UUID.randomUUID(), saga, f.number(), f.user(), "100.00",
                "Metro Gas 1234567890");
        awaitRecords(replies, saga.toString(), 1);

        var result = getJson("/api/accounts/" + f.number() + "/entries", f.user());

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString()).contains("PAYMENT_DEBIT").contains(saga.toString())
                .contains("Metro Gas 1234567890");
    }
}
