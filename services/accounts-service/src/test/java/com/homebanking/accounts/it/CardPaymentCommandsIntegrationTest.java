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

/** SPEC-016 AC-016-11: the card payment debit of cards-service (entry type CARD_PAYMENT, replies on cards.replies). */
class CardPaymentCommandsIntegrationTest extends AccountsIntegrationTestSupport {

    static final String CARD_REPLIES = "cards.replies";

    private void debit(String entryType, String replyTo, UUID operation, UUID saga, String account, UUID requestedBy,
                       String amount, String description) {
        String json = debitJson(operation, saga, account, requestedBy, amount, "ARS")
                .replaceFirst("\"entryType\":\"[A-Z_]+\"", "\"entryType\":\"" + entryType + "\"")
                .replace("\"description\":\"test debit\"", "\"description\":\"" + description + "\"");
        sendCommand(UUID.randomUUID().toString(), "DebitAccount.v1", account, json, replyTo, "corr-" + saga);
    }

    private void credit(String entryType, String replyTo, UUID operation, UUID saga, String account, String amount,
                        String currency) {
        String json = creditJson(operation, saga, account, amount, currency, entryType);
        sendCommand(UUID.randomUUID().toString(), "CreditAccount.v1", account, json, replyTo, "corr-" + saga);
    }

    // AC-016-11
    @Test
    void cardPayment_fromCardsReplies_debitsRecordsEntryWithPaymentIdAndRepliesThere() throws Exception {
        Fixture f = fundedAccount("5000.00");
        KafkaTestConsumer replies = consumer(CARD_REPLIES);
        KafkaTestConsumer otherReplies = consumer(REPLIES);
        KafkaTestConsumer events = consumer(EVENTS);
        UUID operation = UUID.randomUUID();
        UUID payment = UUID.randomUUID();

        debit("CARD_PAYMENT", CARD_REPLIES, operation, payment, f.number(), f.user(), "1150.00",
                "Card payment •••• 1234");

        ConsumerRecord<String, String> reply = awaitRecords(replies, payment.toString(), 1).getFirst();
        assertThat(KafkaTestConsumer.headers(reply).get("messageType")).isEqualTo("AccountDebited.v1");
        Map<String, Object> payload = json(reply.value());
        assertThat(payload.get("operationId")).isEqualTo(operation.toString());
        assertThat(payload.get("sagaId")).isEqualTo(payment.toString());
        assertThat(payload.get("balanceAfter")).isEqualTo("3850.00");
        assertThat(balanceOf(f.number())).isEqualByComparingTo("3850.00");
        Map<String, Object> entry = jdbc.queryForMap("select description, reference from ledger_entry "
                + "where account_number = ? and entry_type = 'CARD_PAYMENT'", f.number());
        assertThat(entry.get("REFERENCE")).isEqualTo(payment.toString());
        assertThat(entry.get("DESCRIPTION")).isEqualTo("Card payment •••• 1234");
        Map<String, Object> ledger = awaitRecords(events, f.number(), 3).stream()
                .filter(r -> "LedgerEntryRecorded.v1".equals(KafkaTestConsumer.headers(r).get("messageType")))
                .map(r -> json(r.value()))
                .filter(p -> "CARD_PAYMENT".equals(p.get("entryType"))).findFirst().orElseThrow();
        assertThat(ledger.get("amount")).isEqualTo("1150.00");
        assertThat(ledger.get("reference")).isEqualTo(payment.toString());
        assertThat(otherReplies.drainToEnd()).noneMatch(r -> payment.toString().equals(r.key()));
    }

    // AC-016-11: same operationId twice -> applied once, the reply repeated
    @Test
    void cardPayment_sameOperationIdTwice_isAppliedOnce_andRepliedEachTime() throws Exception {
        Fixture f = fundedAccount("1000.00");
        KafkaTestConsumer replies = consumer(CARD_REPLIES);
        UUID operation = UUID.randomUUID();
        UUID payment = UUID.randomUUID();

        for (int i = 0; i < 3; i++) {
            debit("CARD_PAYMENT", CARD_REPLIES, operation, payment, f.number(), f.user(), "100.00", "Card payment •••• 1");
        }

        assertThat(awaitRecords(replies, payment.toString(), 3)).hasSize(3);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("900.00");
        assertThat(jdbc.queryForObject("select count(*) from ledger_entry where account_number = ? "
                + "and entry_type = 'CARD_PAYMENT'", Integer.class, f.number())).isEqualTo(1);
    }

    // AC-016-11: business rejections are replies on cards.replies, never DLT; exactly the balance is accepted
    @Test
    void cardPayment_rejections_replyRejectedOnTheCardsTopic_andExactBalanceIsAccepted() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(CARD_REPLIES);
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        UUID insufficient = UUID.randomUUID();
        UUID wrongOwner = UUID.randomUUID();
        UUID missing = UUID.randomUUID();

        debit("CARD_PAYMENT", CARD_REPLIES, UUID.randomUUID(), insufficient, f.number(), f.user(), "100.01", "x");
        debit("CARD_PAYMENT", CARD_REPLIES, UUID.randomUUID(), wrongOwner, f.number(), UUID.randomUUID(), "10.00", "x");
        debit("CARD_PAYMENT", CARD_REPLIES, UUID.randomUUID(), missing, "9999999999", f.user(), "10.00", "x");

        for (Map.Entry<UUID, String> expected : Map.of(insufficient, "INSUFFICIENT_FUNDS",
                wrongOwner, "NOT_ACCOUNT_OWNER", missing, "ACCOUNT_NOT_FOUND").entrySet()) {
            ConsumerRecord<String, String> reply = awaitRecords(replies, expected.getKey().toString(), 1).getFirst();
            assertThat(KafkaTestConsumer.headers(reply).get("messageType")).isEqualTo("AccountDebitRejected.v1");
            assertThat(json(reply.value()).get("reason")).isEqualTo(expected.getValue());
        }
        assertThat(balanceOf(f.number())).isEqualByComparingTo("100.00");
        UUID exact = UUID.randomUUID();
        debit("CARD_PAYMENT", CARD_REPLIES, UUID.randomUUID(), exact, f.number(), f.user(), "100.00", "x");
        awaitRecords(replies, exact.toString(), 1);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("0.00");
        assertThat(dlt.drainToEnd()).noneMatch(r -> f.number().equals(r.key()));
    }

    // AC-016-11: CreditAccount with CARD_PAYMENT is an invalid message (straight to the DLT), debit with a credit type too
    @Test
    void creditWithCardPayment_goesStraightToTheDlt_noReply_noChange() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(CARD_REPLIES);
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        UUID saga = UUID.randomUUID();

        credit("CARD_PAYMENT", CARD_REPLIES, UUID.randomUUID(), saga, f.number(), "10.00", "ARS");

        ConsumerRecord<String, String> dead = dlt.awaitRecord(f.number(), TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, COMMANDS, f.number(), dead);
        assertThat(replies.withKey(saga.toString())).isEmpty();
        assertThat(balanceOf(f.number())).isEqualByComparingTo("100.00");
    }

    // AC-016-11: the allowlist is exact: other topics, including the DLT of cards, are invalid
    @ParameterizedTest(name = "replyTo={0}")
    @ValueSource(strings = {"cards.replies-dlt", "cards.events", "cards.replies.other", "CARDS.REPLIES"})
    void cardPayment_withReplyToOutsideTheAllowlist_goesStraightToTheDlt_noChange(String replyTo) throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        awaitOutboxDrained();

        debit("CARD_PAYMENT", replyTo, UUID.randomUUID(), UUID.randomUUID(), f.number(), f.user(), "10.00", "x");

        ConsumerRecord<String, String> dead = dlt.awaitRecord(f.number(), TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, COMMANDS, f.number(), dead);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("100.00");
    }

    // AC-016-11: an unknown reply topic is still a DLT (also for the other entry types), the known ones keep working
    @Test
    void unknownReplyTopic_isStillDlt_andOtherTopicsStillWork() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        KafkaTestConsumer replies = consumer(REPLIES);
        awaitOutboxDrained();

        debit("TRANSFER_OUT", "mystery.replies", UUID.randomUUID(), UUID.randomUUID(), f.number(), f.user(), "10.00", "x");
        ConsumerRecord<String, String> dead = dlt.awaitRecord(f.number(), TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, COMMANDS, f.number(), dead);
        UUID saga = UUID.randomUUID();
        debit("TRANSFER_OUT", REPLIES, UUID.randomUUID(), saga, f.number(), f.user(), "10.00", "x");

        assertThat(awaitRecords(replies, saga.toString(), 1)).hasSize(1);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("90.00");
    }
}
