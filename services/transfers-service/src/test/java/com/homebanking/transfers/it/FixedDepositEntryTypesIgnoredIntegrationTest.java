package com.homebanking.transfers.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC-010: transfers-service keeps ignoring LedgerEntryRecorded, also with the new fixed deposit entry types. */
class FixedDepositEntryTypesIgnoredIntegrationTest extends TransfersIntegrationTestSupport {

    // SPEC-010 "transfers-service: no change" (AC-010-18, existing behaviour kept)
    @ParameterizedTest
    @ValueSource(strings = {"FIXED_DEPOSIT_DEBIT", "FIXED_DEPOSIT_PAYOUT"})
    void ledgerEntryRecordedWithFixedDepositEntryTypes_isIgnoredWithoutDlt(String entryType) throws Exception {
        KafkaTestConsumer dlt = consumer(EVENTS_DLT);
        String number = newAccountNumber();
        String json = "{\"entryId\":\"" + UUID.randomUUID() + "\",\"accountNumber\":\"" + number
                + "\",\"ownerId\":\"" + UUID.randomUUID() + "\",\"entryType\":\"" + entryType
                + "\",\"amount\":\"10.00\",\"currency\":\"ARS\",\"balanceAfter\":\"10.00\",\"description\":null,"
                + "\"reference\":\"" + UUID.randomUUID() + "\",\"recordedAt\":\"2026-12-09T10:00:00Z\"}";
        KafkaTestProducer.send(broker, ACCOUNTS_EVENTS, number, json,
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), "LedgerEntryRecorded.v1", "c"));
        String barrier = UUID.randomUUID().toString();
        sendAccountOpened(barrier, number, UUID.randomUUID(), "ARS");   // same key: processed after the ledger entry
        awaitProcessed(barrier);

        assertThat(count("account_replica")).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from account_replica where account_number = ?",
                Integer.class, number)).isEqualTo(1);
        dlt.drainToEnd();
        assertThat(dlt.records()).noneMatch(r -> number.equals(r.key()));
    }
}
