package com.homebanking.transfers.it;

import com.homebanking.testing.kafka.DeadLetterAssertions;
import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class AccountReplicaIntegrationTest extends TransfersIntegrationTestSupport {

    private int rows(String number) {
        return jdbc.queryForObject("select count(*) from account_replica where account_number = ?", Integer.class,
                number);
    }

    // AC-004-12
    @Test
    void accountOpened_deliveredTwiceOrWithNewMessageId_leavesOneReplicaRow() throws Exception {
        String number = newAccountNumber();
        UUID owner = UUID.randomUUID();
        String messageId = UUID.randomUUID().toString();
        String barrier = UUID.randomUUID().toString();

        sendAccountOpened(messageId, number, owner, "ARS");
        sendAccountOpened(messageId, number, owner, "ARS");
        sendAccountOpened(UUID.randomUUID().toString(), number, owner, "ARS");
        sendAccountOpened(barrier, number, owner, "ARS");   // same key => same partition => processed after the rest
        awaitProcessed(barrier);

        assertThat(rows(number)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select owner_id from account_replica where account_number = ?", UUID.class,
                number)).isEqualTo(owner);
        assertThat(jdbc.queryForObject("select currency from account_replica where account_number = ?",
                String.class, number)).isEqualTo("ARS");
    }

    @Test
    void ledgerEntryRecorded_onAccountsEvents_isIgnoredWithoutDlt() throws Exception {
        KafkaTestConsumer dlt = consumer(EVENTS_DLT);
        String number = newAccountNumber();
        String json = "{\"entryId\":\"" + UUID.randomUUID() + "\",\"accountNumber\":\"" + number
                + "\",\"ownerId\":\"" + UUID.randomUUID() + "\",\"entryType\":\"DEPOSIT\",\"amount\":\"10.00\","
                + "\"currency\":\"ARS\",\"balanceAfter\":\"10.00\",\"description\":null,\"reference\":null,"
                + "\"recordedAt\":\"2026-12-09T10:00:00Z\"}";
        KafkaTestProducer.send(broker, ACCOUNTS_EVENTS, number, json,
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), "LedgerEntryRecorded.v1", "c"));
        String barrier = UUID.randomUUID().toString();
        sendAccountOpened(barrier, number, UUID.randomUUID(), "ARS");
        awaitProcessed(barrier);

        assertThat(rows(number)).isEqualTo(1);
        dlt.drainToEnd();
        assertThat(dlt.records()).noneMatch(r -> number.equals(r.key()));
    }

    @Test
    void invalidAccountOpened_goesToDltWithoutRetries_andNoReplicaRow() throws Exception {
        KafkaTestConsumer dlt = consumer(EVENTS_DLT);
        String number = newAccountNumber();
        String json = "{\"accountNumber\":\"" + number + "\",\"type\":\"CAJA_AHORRO\",\"currency\":\"ARS\","
                + "\"openedAt\":\"2026-12-09T10:00:00Z\"}";   // ownerId missing

        KafkaTestProducer.send(broker, ACCOUNTS_EVENTS, number, json,
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), "AccountOpened.v1", "c"));

        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, ACCOUNTS_EVENTS, number,
                dlt.awaitRecord(number, TIMEOUT));
        assertThat(rows(number)).isZero();
    }

    @Test
    void unknownCurrencyInAccountOpened_goesToDlt() throws Exception {
        KafkaTestConsumer dlt = consumer(EVENTS_DLT);
        String number = newAccountNumber();
        String json = "{\"accountNumber\":\"" + number + "\",\"ownerId\":\"" + UUID.randomUUID()
                + "\",\"type\":\"CAJA_AHORRO\",\"currency\":\"EUR\",\"openedAt\":\"2026-12-09T10:00:00Z\"}";

        KafkaTestProducer.send(broker, ACCOUNTS_EVENTS, number, json,
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), "AccountOpened.v1", "c"));

        dlt.awaitRecord(number, TIMEOUT);
        await().untilAsserted(() -> assertThat(rows(number)).isZero());
    }
}
