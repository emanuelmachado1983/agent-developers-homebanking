package com.homebanking.movements.it;

import com.homebanking.testing.kafka.DeadLetterAssertions;
import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC-016 AC-016-12: the CARD_PAYMENT ledger entries in the statement. */
class CardPaymentMovementsIntegrationTest extends MovementsIntegrationTestSupport {

    private static Instant t(int hours) {
        return BASE.plus(Duration.ofHours(hours));
    }

    // AC-016-12
    @Test
    void cardPayment_appearsAsDebitWithCardPaymentId_andOtherLinksNull() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        UUID paymentId = UUID.randomUUID();
        UUID cardEntry = UUID.randomUUID();
        UUID plain = UUID.randomUUID();
        awaitProcessed(
                openAccount(number, owner, "CAJA_AHORRO", "ARS"),
                ledger(plain, number, owner, "DEPOSIT", "5000.00", "ARS", "5000.00", null, null, t(0)),
                ledger(cardEntry, number, owner, "CARD_PAYMENT", "1150.00", "ARS", "3850.00",
                        "Card payment •••• 1234", paymentId.toString(), t(1)));

        List<Map<String, Object>> content = content(list(owner, null));

        Map<String, Object> debit = byEntry(content, cardEntry);
        assertThat(debit.get("entryType")).isEqualTo("CARD_PAYMENT");
        assertThat(debit.get("direction")).isEqualTo("DEBIT");
        assertThat(debit.get("cardPaymentId")).isEqualTo(paymentId.toString());
        assertThat(debit.get("amount")).isEqualTo("1150.00");
        assertThat(debit.get("description")).isEqualTo("Card payment •••• 1234");
        assertThat(debit).containsKeys("transfer", "fixedDepositId", "paymentId", "loanId");
        assertThat(debit.get("transfer")).isNull();
        assertThat(debit.get("fixedDepositId")).isNull();
        assertThat(debit.get("paymentId")).isNull();
        assertThat(debit.get("loanId")).isNull();
        // every other movement has the field, null
        Map<String, Object> deposit = byEntry(content, plain);
        assertThat(deposit).containsKey("cardPaymentId");
        assertThat(deposit.get("cardPaymentId")).isNull();
    }

    // AC-016-12: the filter accepts the new type
    @Test
    void entryTypeFilter_acceptsCardPayment() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        UUID dep = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        UUID loan = UUID.randomUUID();
        awaitProcessed(
                ledger(dep, number, owner, "DEPOSIT", "5000.00", "ARS", "5000.00", null, null, t(0)),
                ledger(card, number, owner, "CARD_PAYMENT", "100.00", "ARS", "4900.00", "Card payment •••• 1",
                        UUID.randomUUID().toString(), t(1)),
                ledger(loan, number, owner, "LOAN_INSTALLMENT", "100.00", "ARS", "4800.00", "Loan installment 1/6",
                        UUID.randomUUID().toString(), t(2)));

        assertThat(content(list(owner, "entryType=CARD_PAYMENT"))).extracting(m -> m.get("entryId"))
                .containsExactly(card.toString());
    }

    // AC-016-12: another user never sees it
    @Test
    void cardPaymentEntry_isNeverVisibleToAnotherUser() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        awaitProcessed(ledger(UUID.randomUUID(), number, owner, "CARD_PAYMENT", "10.00", "ARS", "10.00", "x",
                UUID.randomUUID().toString(), t(0)));

        assertThat(content(list(UUID.randomUUID(), null))).isEmpty();
    }

    // AC-016-12: a CARD_PAYMENT entry with a null or non-UUID reference is an invalid message (-> DLT)
    @Test
    void cardPaymentWithNullOrNonUuidReference_goesToAccountsDltAndStoresNothing() throws Exception {
        UUID owner = UUID.randomUUID();
        KafkaTestConsumer dlt = consumer(ACCOUNTS_DLT);
        for (String reference : new String[]{null, "not-a-uuid", ""}) {
            String number = newAccountNumber();
            UUID entry = UUID.randomUUID();
            String json = ledgerJson(entry, number, owner, "CARD_PAYMENT", "10.00", "ARS", "0.00", null, reference, t(0));
            String messageId = msgId();
            PRODUCED_MESSAGE_IDS.add(messageId);
            KafkaTestProducer.send(broker, ACCOUNTS_EVENTS, number, json,
                    KafkaTestProducer.envelope(messageId, "LedgerEntryRecorded.v1", "corr-card-dlt"));

            ConsumerRecord<String, String> dead = dlt.awaitRecord(number, TIMEOUT);

            DeadLetterAssertions.assertReachedDltWithoutRetries(broker, ACCOUNTS_EVENTS, number, dead);
            assertThat(jdbc.queryForObject("select count(*) from movement where entry_id = ?", Integer.class,
                    entry)).isZero();
        }
        assertThat(content(list(owner, null))).isEmpty();
    }
}
