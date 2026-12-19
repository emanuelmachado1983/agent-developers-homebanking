package com.homebanking.fixeddeposits.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC-016: fixed-deposits-service keeps ignoring LedgerEntryRecorded, also with the CARD_PAYMENT entry type. */
class CardPaymentEntryTypeIgnoredIntegrationTest extends FixedDepositsIntegrationTestSupport {

    // AC-016-12
    @ParameterizedTest
    @ValueSource(strings = {"CARD_PAYMENT"})
    void ledgerEntryRecordedWithCardPaymentEntryType_isIgnoredWithoutDlt(String entryType) {
        KafkaTestConsumer dlt = consumer(EVENTS_DLT);
        String number = newAccountNumber();
        String json = "{\"entryId\":\"" + UUID.randomUUID() + "\",\"accountNumber\":\"" + number
                + "\",\"ownerId\":\"" + UUID.randomUUID() + "\",\"entryType\":\"" + entryType + "\","
                + "\"amount\":\"10.00\",\"currency\":\"ARS\",\"balanceAfter\":\"10.00\","
                + "\"description\":\"Loan\",\"reference\":\"" + UUID.randomUUID()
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
}
