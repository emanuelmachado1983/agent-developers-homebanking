package com.homebanking.fixeddeposits.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AccountReplicaIntegrationTest extends FixedDepositsIntegrationTestSupport {

    // AC-010-15
    @Test
    void accountOpenedDeliveredTwice_leavesOneReplicaRowWithOwnerAndCurrency() {
        String number = newAccountNumber();
        UUID owner = UUID.randomUUID();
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

    // AC-010-15: other messages on accounts.events (any LedgerEntryRecorded, new entry types included) are ignored
    @Test
    void ledgerEntryRecorded_isIgnored_withoutDltAndWithoutPoisoningTheConsumer() {
        KafkaTestConsumer dlt = consumer(EVENTS_DLT);
        int replicas = count("account_replica");
        for (String type : new String[]{"FIXED_DEPOSIT_DEBIT", "FIXED_DEPOSIT_PAYOUT", "DEPOSIT", "TRANSFER_OUT"}) {
            String key = newAccountNumber();
            String json = "{\"entryId\":\"" + UUID.randomUUID() + "\",\"accountNumber\":\"" + key
                    + "\",\"ownerId\":\"" + UUID.randomUUID() + "\",\"entryType\":\"" + type
                    + "\",\"amount\":\"10.00\",\"currency\":\"ARS\",\"balanceAfter\":\"90.00\","
                    + "\"description\":null,\"reference\":\"" + UUID.randomUUID()
                    + "\",\"recordedAt\":\"2026-12-09T10:00:00Z\"}";
            String messageId = UUID.randomUUID().toString();
            KafkaTestProducer.send(broker, ACCOUNTS_EVENTS, key, json,
                    KafkaTestProducer.envelope(messageId, "LedgerEntryRecorded.v1", "corr-ledger"));
        }
        // a valid AccountOpened after them is still processed
        UUID owner = UUID.randomUUID();
        String number = openAccount(owner, "ARS");

        assertThat(count("account_replica")).isEqualTo(replicas + 1);
        assertThat(number).isNotBlank();
        dlt.drainToEnd();
        assertThat(dlt.records()).as("ledger events are not poison").noneMatch(r -> r.value() != null && r.value().contains("\"entryType\""));
    }

    // AC-010-15: an unknown currency is an invalid message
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
