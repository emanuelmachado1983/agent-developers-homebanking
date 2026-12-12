package com.homebanking.movements.it;

import com.homebanking.testing.kafka.DeadLetterAssertions;
import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** AC-006-13: poison / invalid messages end in {@code <topic>-dlt} without retries and store nothing. */
class DeadLetterIntegrationTest extends MovementsIntegrationTestSupport {

    private void assertDeadLettered(String topic, String dltTopic, String key, String payload, String type)
            throws Exception {
        KafkaTestConsumer dlt = consumer(dltTopic);
        String messageId = msgId();
        PRODUCED_MESSAGE_IDS.add(messageId);
        KafkaTestProducer.send(broker, topic, key, payload.getBytes(StandardCharsets.UTF_8),
                KafkaTestProducer.envelope(messageId, type, "corr-dlt"));

        ConsumerRecord<String, String> dead = dlt.awaitRecord(key, TIMEOUT);

        assertThat(dead.key()).isEqualTo(key);
        assertThat(dead.value()).isEqualTo(payload);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, topic, key, dead);
        assertThat(KafkaTestConsumer.headers(dead)).containsKey("messageType");
    }

    private void assertAccountsDlt(String description, String payload, String type, UUID owner) throws Exception {
        String key = newAccountNumber();
        assertDeadLettered(ACCOUNTS_EVENTS, ACCOUNTS_DLT, key, payload.replace("@KEY@", key), type);
        assertThat(content(list(owner, null))).as(description).isEmpty();
    }

    private Map<String, String> ledgerCases(UUID owner) {
        String ok = ledgerJson(UUID.randomUUID(), "@KEY@", owner, "DEPOSIT", "10.00", "ARS", "10.00", null, null, BASE);
        Map<String, String> cases = new LinkedHashMap<>();
        cases.put("missing ownerId", ok.replace("\"ownerId\":\"" + owner + "\",", ""));
        cases.put("missing entryId", ok.replaceFirst("\"entryId\":\"[^\"]+\",", ""));
        cases.put("missing amount", ok.replace("\"amount\":\"10.00\",", ""));
        cases.put("unknown entryType", ok.replace("\"DEPOSIT\"", "\"BONUS\""));
        cases.put("unknown currency", ledgerJson(UUID.randomUUID(), "@KEY@", owner, "DEPOSIT", "10.00", "EUR",
                "10.00", null, null, BASE));
        cases.put("amount with one decimal", ledgerJson(UUID.randomUUID(), "@KEY@", owner, "DEPOSIT", "10.5", "ARS",
                "10.50", null, null, BASE));
        cases.put("amount with three decimals", ledgerJson(UUID.randomUUID(), "@KEY@", owner, "DEPOSIT", "10.555",
                "ARS", "10.50", null, null, BASE));
        cases.put("amount zero", ledgerJson(UUID.randomUUID(), "@KEY@", owner, "DEPOSIT", "0.00", "ARS", "10.00",
                null, null, BASE));
        cases.put("amount negative", ledgerJson(UUID.randomUUID(), "@KEY@", owner, "DEPOSIT", "-5.00", "ARS",
                "10.00", null, null, BASE));
        cases.put("balanceAfter negative", ledgerJson(UUID.randomUUID(), "@KEY@", owner, "DEPOSIT", "5.00", "ARS",
                "-1.00", null, null, BASE));
        cases.put("amount as JSON number", ok.replace("\"amount\":\"10.00\"", "\"amount\":10.00"));
        cases.put("amount not numeric", ledgerJson(UUID.randomUUID(), "@KEY@", owner, "DEPOSIT", "abc", "ARS",
                "10.00", null, null, BASE));
        cases.put("not json", "this is not json {{{");
        return cases;
    }

    // AC-006-13
    @Test
    void invalidLedgerEntryRecorded_goesToAccountsDlt_andNothingIsStored() throws Exception {
        UUID owner = UUID.randomUUID();
        for (var entry : ledgerCases(owner).entrySet()) {
            assertAccountsDlt(entry.getKey(), entry.getValue(), "LedgerEntryRecorded.v1", owner);
        }
    }

    // AC-006-13
    @Test
    void invalidAccountOpened_goesToAccountsDlt() throws Exception {
        UUID owner = UUID.randomUUID();
        String ok = accountOpenedJson("@KEY@", owner, "CAJA_AHORRO", "ARS", BASE);
        assertAccountsDlt("missing ownerId", ok.replace("\"ownerId\":\"" + owner + "\",", ""), "AccountOpened.v1",
                owner);
        assertAccountsDlt("unknown currency", ok.replace("\"ARS\"", "\"EUR\""), "AccountOpened.v1", owner);
        assertAccountsDlt("missing type", ok.replace("\"type\":\"CAJA_AHORRO\",", ""), "AccountOpened.v1", owner);
    }

    // AC-006-13
    @Test
    void invalidTransferEvents_goToTransfersDlt_andStoreNoOutcome() throws Exception {
        UUID transferId = UUID.randomUUID();
        String ok = transferCompletedJson(transferId, "0000000001", "0000000002", "10.00", "ARS", BASE);
        Map<String, String> cases = new LinkedHashMap<>();
        cases.put("missing transferId", ok.replaceFirst("\"transferId\":\"[^\"]+\",", ""));
        cases.put("missing destination", ok.replace("\"destinationAccountNumber\":\"0000000002\",", ""));
        cases.put("unknown currency", ok.replace("\"ARS\"", "\"EUR\""));
        cases.put("amount format", ok.replace("\"10.00\"", "\"10.5\""));
        cases.put("amount as JSON number", ok.replace("\"10.00\"", "10.00"));
        cases.put("not json", "garbage");
        for (var entry : cases.entrySet()) {
            String key = UUID.randomUUID().toString();
            assertDeadLettered(TRANSFERS_EVENTS, TRANSFERS_DLT, key, entry.getValue(), "TransferCompleted.v1");
        }
        String failedOk = transferFailedJson(transferId, "0000000001", "0000000002", "10.00", "ARS", "X", true, BASE);
        assertDeadLettered(TRANSFERS_EVENTS, TRANSFERS_DLT, UUID.randomUUID().toString(),
                failedOk.replace(",\"compensated\":true", ""), "TransferFailed.v1");
        // nothing was stored for that transferId, so a movement referencing it is still in progress
        UUID owner = UUID.randomUUID();
        awaitProcessed(ledger(UUID.randomUUID(), "0000000001", owner, "TRANSFER_OUT", "10.00", "ARS", "0.00", null,
                transferId.toString(), BASE));
        @SuppressWarnings("unchecked")
        Map<String, Object> transfer = (Map<String, Object>) content(list(owner, null)).getFirst().get("transfer");
        assertThat(transfer.get("status")).isEqualTo("IN_PROGRESS");
    }

    // AC-006-13
    @Test
    void poisonOnTransfersEvents_withUnknownMessageType_goesToDlt() throws Exception {
        String key = UUID.randomUUID().toString();
        assertDeadLettered(TRANSFERS_EVENTS, TRANSFERS_DLT, key, "{\"foo\":\"bar\"}", "Nonsense.v9");
    }

    // AC-006-13 (business situations are not poison)
    @Test
    void validMessages_neverGoToDlt() throws Exception {
        KafkaTestConsumer accountsDlt = consumer(ACCOUNTS_DLT);
        KafkaTestConsumer transfersDlt = consumer(TRANSFERS_DLT);
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        UUID transferId = UUID.randomUUID();
        awaitProcessed(
                openAccount(number, owner, "CAJA_AHORRO", "ARS"),
                deposit(number, owner, "1.00", "1.00", BASE),
                completed(transferId, number, newAccountNumber(), "1.00", "ARS"),
                failed(transferId, number, newAccountNumber(), "1.00", "ARS", false));

        accountsDlt.drainToEnd();
        transfersDlt.drainToEnd();
        assertThat(accountsDlt.records()).noneMatch(r -> number.equals(r.key()));
        assertThat(transfersDlt.records()).noneMatch(r -> transferId.toString().equals(r.key()));
    }
}
