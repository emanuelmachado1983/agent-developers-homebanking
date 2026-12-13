package com.homebanking.movements.it;

import com.homebanking.testing.kafka.DeadLetterAssertions;
import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC-010 AC-010-14: the two fixed deposit ledger entries in the statement. */
class FixedDepositMovementsIntegrationTest extends MovementsIntegrationTestSupport {

    private static Instant t(int hours) {
        return BASE.plus(Duration.ofHours(hours));
    }

    // AC-010-14
    @Test
    void fixedDepositEntries_appearWithRightDirectionFixedDepositIdAndNullTransfer() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        UUID depositId = UUID.randomUUID();
        UUID debitEntry = UUID.randomUUID();
        UUID payoutEntry = UUID.randomUUID();
        UUID plainDeposit = UUID.randomUUID();
        awaitProcessed(
                openAccount(number, owner, "CAJA_AHORRO", "ARS"),
                ledger(plainDeposit, number, owner, "DEPOSIT", "100000.00", "ARS", "100000.00", null, null, t(0)),
                ledger(debitEntry, number, owner, "FIXED_DEPOSIT_DEBIT", "100000.00", "ARS", "0.00", null,
                        depositId.toString(), t(1)),
                ledger(payoutEntry, number, owner, "FIXED_DEPOSIT_PAYOUT", "102383.56", "ARS", "102383.56", null,
                        depositId.toString(), t(2)));

        List<Map<String, Object>> content = content(list(owner, null));

        Map<String, Object> debit = byEntry(content, debitEntry);
        assertThat(debit.get("entryType")).isEqualTo("FIXED_DEPOSIT_DEBIT");
        assertThat(debit.get("direction")).isEqualTo("DEBIT");
        assertThat(debit.get("fixedDepositId")).isEqualTo(depositId.toString());
        assertThat(debit).containsKey("transfer");
        assertThat(debit.get("transfer")).isNull();
        assertThat(debit.get("amount")).isEqualTo("100000.00");
        assertThat(debit.get("balanceAfter")).isEqualTo("0.00");
        assertThat(debit.get("accountType")).isEqualTo("CAJA_AHORRO");
        Map<String, Object> payout = byEntry(content, payoutEntry);
        assertThat(payout.get("entryType")).isEqualTo("FIXED_DEPOSIT_PAYOUT");
        assertThat(payout.get("direction")).isEqualTo("CREDIT");
        assertThat(payout.get("fixedDepositId")).isEqualTo(depositId.toString());
        assertThat(payout.get("transfer")).isNull();
        assertThat(payout.get("amount")).isEqualTo("102383.56");
        // every other movement keeps a null fixedDepositId (the field is always present)
        Map<String, Object> plain = byEntry(content, plainDeposit);
        assertThat(plain).containsKey("fixedDepositId");
        assertThat(plain.get("fixedDepositId")).isNull();
    }

    // AC-010-14: transfers keep fixedDepositId null
    @Test
    void transferMovements_haveNullFixedDepositId() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        UUID entry = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        awaitProcessed(ledger(entry, number, owner, "TRANSFER_OUT", "5.00", "ARS", "10.00", null,
                transferId.toString(), t(0)));

        Map<String, Object> movement = byEntry(content(list(owner, null)), entry);

        assertThat(movement).containsKey("fixedDepositId");
        assertThat(movement.get("fixedDepositId")).isNull();
    }

    // AC-010-14: the entryType filter accepts the new types
    @Test
    void entryTypeFilter_acceptsTheNewTypesAloneAndCombined() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        UUID depositId = UUID.randomUUID();
        UUID dep = UUID.randomUUID(), fdDebit = UUID.randomUUID(), fdPayout = UUID.randomUUID();
        awaitProcessed(
                ledger(dep, number, owner, "DEPOSIT", "500.00", "ARS", "500.00", null, null, t(0)),
                ledger(fdDebit, number, owner, "FIXED_DEPOSIT_DEBIT", "500.00", "ARS", "0.00", null,
                        depositId.toString(), t(1)),
                ledger(fdPayout, number, owner, "FIXED_DEPOSIT_PAYOUT", "510.00", "ARS", "510.00", null,
                        depositId.toString(), t(2)));

        assertThat(ids(owner, "entryType=FIXED_DEPOSIT_DEBIT")).containsExactly(fdDebit);
        assertThat(ids(owner, "entryType=FIXED_DEPOSIT_PAYOUT")).containsExactly(fdPayout);
        assertThat(ids(owner, "entryType=FIXED_DEPOSIT_DEBIT&entryType=FIXED_DEPOSIT_PAYOUT"))
                .containsExactlyInAnyOrder(fdDebit, fdPayout);
        assertThat(ids(owner, "entryType=DEPOSIT&entryType=FIXED_DEPOSIT_PAYOUT"))
                .containsExactlyInAnyOrder(dep, fdPayout);
        MvcResult bad = getJson("/api/movements?entryType=FIXED_DEPOSIT", owner);
        assertThat(bad.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(bad).get("errorCode")).isEqualTo("VALIDATION_ERROR");
    }

    // AC-010-14: a paid deposit nets to +interest in the summary
    @Test
    void summary_ofAPaidDeposit_netsToTheInterest() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        UUID depositId = UUID.randomUUID();
        awaitProcessed(
                ledger(UUID.randomUUID(), number, owner, "FIXED_DEPOSIT_DEBIT", "100000.00", "ARS", "0.00", null,
                        depositId.toString(), t(1)),
                ledger(UUID.randomUUID(), number, owner, "FIXED_DEPOSIT_PAYOUT", "102383.56", "ARS", "102383.56",
                        null, depositId.toString(), t(2)));

        List<Map<String, Object>> totals = totals(owner, null);

        assertThat(totals).hasSize(1);
        assertThat(totals.getFirst().get("credits")).isEqualTo("102383.56");
        assertThat(totals.getFirst().get("debits")).isEqualTo("100000.00");
        assertThat(totals.getFirst().get("net")).isEqualTo("2383.56");
        assertThat(((Number) totals.getFirst().get("count")).intValue()).isEqualTo(2);
        // the summary filter by the new type
        List<Map<String, Object>> debitsOnly = totals(owner, "entryType=FIXED_DEPOSIT_DEBIT");
        assertThat(debitsOnly.getFirst().get("debits")).isEqualTo("100000.00");
        assertThat(debitsOnly.getFirst().get("credits")).isEqualTo("0.00");
    }

    // AC-010-14: another user never sees a deposit's entries
    @Test
    void fixedDepositEntries_areNeverVisibleToAnotherUser() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        String number = newAccountNumber();
        awaitProcessed(ledger(UUID.randomUUID(), number, owner, "FIXED_DEPOSIT_DEBIT", "10.00", "ARS", "0.00", null,
                UUID.randomUUID().toString(), t(0)));

        assertThat(content(list(other, null))).isEmpty();
        assertThat(getJson("/api/movements", owner).getResponse().getStatus()).isEqualTo(200);
    }

    // AC-010-14: a FIXED_DEPOSIT_* entry with a null or non-UUID reference is an invalid message (-> DLT)
    @ParameterizedTest
    @ValueSource(strings = {"FIXED_DEPOSIT_DEBIT", "FIXED_DEPOSIT_PAYOUT"})
    void fixedDepositEntryWithNullOrNonUuidReference_goesToAccountsDltAndStoresNothing(String entryType)
            throws Exception {
        UUID owner = UUID.randomUUID();
        KafkaTestConsumer dlt = consumer(ACCOUNTS_DLT);
        for (String reference : new String[]{null, "not-a-uuid", ""}) {
            String number = newAccountNumber();
            UUID entry = UUID.randomUUID();
            String json = ledgerJson(entry, number, owner, entryType, "10.00", "ARS", "0.00", null, reference, t(0));
            String messageId = msgId();
            PRODUCED_MESSAGE_IDS.add(messageId);
            KafkaTestProducer.send(broker, ACCOUNTS_EVENTS, number, json,
                    KafkaTestProducer.envelope(messageId, "LedgerEntryRecorded.v1", "corr-fd-dlt"));

            ConsumerRecord<String, String> dead = dlt.awaitRecord(number, TIMEOUT);

            DeadLetterAssertions.assertReachedDltWithoutRetries(broker, ACCOUNTS_EVENTS, number, dead);
            assertThat(jdbc.queryForObject("select count(*) from movement where entry_id = ?", Integer.class,
                    entry)).isZero();
        }
        assertThat(content(list(owner, null))).isEmpty();
    }

    // AC-010-14: the same entry delivered twice is stored once (idempotent projection)
    @Test
    void fixedDepositEntryDeliveredTwice_isStoredOnce() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        UUID entry = UUID.randomUUID();
        String json = ledgerJson(entry, number, owner, "FIXED_DEPOSIT_DEBIT", "10.00", "ARS", "0.00", null,
                UUID.randomUUID().toString(), t(0));
        String messageId = msgId();
        for (int i = 0; i < 2; i++) {
            send(ACCOUNTS_EVENTS, number, json, messageId, "LedgerEntryRecorded.v1");
        }
        awaitProcessed(send(ACCOUNTS_EVENTS, number, json, msgId(), "LedgerEntryRecorded.v1"));

        assertThat(content(list(owner, null))).hasSize(1);
    }

    private Set<UUID> ids(UUID owner, String query) throws Exception {
        return content(list(owner, query + "&size=100")).stream()
                .map(m -> UUID.fromString((String) m.get("entryId"))).collect(Collectors.toSet());
    }
}
