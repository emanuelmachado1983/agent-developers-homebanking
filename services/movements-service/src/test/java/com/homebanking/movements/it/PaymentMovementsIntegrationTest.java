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

/** SPEC-012 AC-012-12: the payment ledger entry in the statement. */
class PaymentMovementsIntegrationTest extends MovementsIntegrationTestSupport {

    private static Instant t(int hours) {
        return BASE.plus(Duration.ofHours(hours));
    }

    // AC-012-12
    @Test
    void paymentEntry_appearsAsDebitWithPaymentIdAndNullTransferAndFixedDepositId() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        UUID paymentId = UUID.randomUUID();
        UUID entry = UUID.randomUUID();
        UUID plain = UUID.randomUUID();
        awaitProcessed(
                openAccount(number, owner, "CAJA_AHORRO", "ARS"),
                ledger(plain, number, owner, "DEPOSIT", "20000.00", "ARS", "20000.00", null, null, t(0)),
                ledger(entry, number, owner, "PAYMENT_DEBIT", "15000.00", "ARS", "5000.00",
                        "Northern Electric 00123456", paymentId.toString(), t(1)));

        List<Map<String, Object>> content = content(list(owner, null));

        Map<String, Object> payment = byEntry(content, entry);
        assertThat(payment.get("entryType")).isEqualTo("PAYMENT_DEBIT");
        assertThat(payment.get("direction")).isEqualTo("DEBIT");
        assertThat(payment.get("paymentId")).isEqualTo(paymentId.toString());
        assertThat(payment).containsKeys("transfer", "fixedDepositId");
        assertThat(payment.get("transfer")).isNull();
        assertThat(payment.get("fixedDepositId")).isNull();
        assertThat(payment.get("description")).isEqualTo("Northern Electric 00123456");
        assertThat(payment.get("amount")).isEqualTo("15000.00");
        // every other movement has the field, null
        Map<String, Object> deposit = byEntry(content, plain);
        assertThat(deposit).containsKey("paymentId");
        assertThat(deposit.get("paymentId")).isNull();
    }

    // AC-012-12: the filter accepts the new type
    @Test
    void entryTypeFilter_acceptsPaymentDebit() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        UUID dep = UUID.randomUUID();
        UUID pay = UUID.randomUUID();
        awaitProcessed(
                ledger(dep, number, owner, "DEPOSIT", "500.00", "ARS", "500.00", null, null, t(0)),
                ledger(pay, number, owner, "PAYMENT_DEBIT", "100.00", "ARS", "400.00", "Metro Gas 1234567890",
                        UUID.randomUUID().toString(), t(1)));

        List<Map<String, Object>> content = content(list(owner, "entryType=PAYMENT_DEBIT"));

        assertThat(content).extracting(m -> m.get("entryId")).containsExactly(pay.toString());
    }

    // AC-012-12: another user never sees it
    @Test
    void paymentEntry_isNeverVisibleToAnotherUser() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        awaitProcessed(ledger(UUID.randomUUID(), number, owner, "PAYMENT_DEBIT", "10.00", "ARS", "0.00", "x",
                UUID.randomUUID().toString(), t(0)));

        assertThat(content(list(UUID.randomUUID(), null))).isEmpty();
    }

    // AC-012-12: a PAYMENT_DEBIT entry with a null or non-UUID reference is an invalid message (-> DLT)
    @Test
    void paymentEntryWithNullOrNonUuidReference_goesToAccountsDltAndStoresNothing() throws Exception {
        UUID owner = UUID.randomUUID();
        KafkaTestConsumer dlt = consumer(ACCOUNTS_DLT);
        for (String reference : new String[]{null, "not-a-uuid", ""}) {
            String number = newAccountNumber();
            UUID entry = UUID.randomUUID();
            String json = ledgerJson(entry, number, owner, "PAYMENT_DEBIT", "10.00", "ARS", "0.00", null, reference,
                    t(0));
            String messageId = msgId();
            PRODUCED_MESSAGE_IDS.add(messageId);
            KafkaTestProducer.send(broker, ACCOUNTS_EVENTS, number, json,
                    KafkaTestProducer.envelope(messageId, "LedgerEntryRecorded.v1", "corr-pay-dlt"));

            ConsumerRecord<String, String> dead = dlt.awaitRecord(number, TIMEOUT);

            DeadLetterAssertions.assertReachedDltWithoutRetries(broker, ACCOUNTS_EVENTS, number, dead);
            assertThat(jdbc.queryForObject("select count(*) from movement where entry_id = ?", Integer.class,
                    entry)).isZero();
        }
        assertThat(content(list(owner, null))).isEmpty();
    }
}
