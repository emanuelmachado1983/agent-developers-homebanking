package com.homebanking.cards.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The accounts replica fed by accounts.events (AC-016-01 depends on it) and the ignored ledger entries. */
class CardsAccountReplicaIntegrationTest extends CardsIntegrationTestSupport {

    // AC-016-01: AccountOpened fills the replica; idempotent upsert
    @Test
    void accountOpened_isStored_andRedeliveryDoesNotDuplicate() {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        String messageId = UUID.randomUUID().toString();

        sendAccountOpened(messageId, number, owner, "USD");
        sendAccountOpened(messageId, number, owner, "USD");
        String other = UUID.randomUUID().toString();
        sendAccountOpened(other, number, owner, "USD");
        awaitProcessed(other);

        assertThat(jdbc.queryForObject("select count(*) from account_replica where account_number = ?",
                Integer.class, number)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select currency from account_replica where account_number = ?",
                String.class, number)).isEqualTo("USD");
        assertThat(jdbc.queryForObject("select owner_id from account_replica where account_number = ?",
                UUID.class, number)).isEqualTo(owner);
    }

    // AC-016-12: ledger entries (CARD_PAYMENT included) are ignored: no replica change, no DLT
    @ParameterizedTest
    @ValueSource(strings = {"CARD_PAYMENT", "LOAN_INSTALLMENT", "DEPOSIT", "PAYMENT_DEBIT"})
    void ledgerEntryRecorded_isIgnored_withoutDlt(String entryType) {
        KafkaTestConsumer dlt = consumer(EVENTS_DLT);
        String number = newAccountNumber();
        String json = "{\"entryId\":\"" + UUID.randomUUID() + "\",\"accountNumber\":\"" + number
                + "\",\"ownerId\":\"" + UUID.randomUUID() + "\",\"entryType\":\"" + entryType + "\","
                + "\"amount\":\"10.00\",\"currency\":\"ARS\",\"balanceAfter\":\"10.00\","
                + "\"description\":\"x\",\"reference\":\"" + UUID.randomUUID()
                + "\",\"recordedAt\":\"2026-12-09T10:00:00Z\"}";
        KafkaTestProducer.send(broker, ACCOUNTS_EVENTS, number, json,
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), "LedgerEntryRecorded.v1", "c"));
        String barrier = UUID.randomUUID().toString();
        sendAccountOpened(barrier, number, UUID.randomUUID(), "ARS"); // same key: processed after the ledger entry
        awaitProcessed(barrier);

        assertThat(jdbc.queryForObject("select count(*) from account_replica where account_number = ?",
                Integer.class, number)).isEqualTo(1);
        dlt.drainToEnd();
        assertThat(dlt.records()).noneMatch(r -> number.equals(r.key()));
    }

    // AC-016-01: an unknown currency is an invalid message
    @Test
    void accountOpenedWithUnknownCurrency_goesToTheDlt_andStoresNothing() {
        KafkaTestConsumer dlt = consumer(EVENTS_DLT);
        String number = newAccountNumber();

        sendAccountOpened(UUID.randomUUID().toString(), number, UUID.randomUUID(), "EUR");

        assertThat(dlt.awaitRecord(number, TIMEOUT)).isNotNull();
        assertThat(jdbc.queryForObject("select count(*) from account_replica where account_number = ?",
                Integer.class, number)).isZero();
    }
}
