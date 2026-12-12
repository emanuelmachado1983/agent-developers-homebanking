package com.homebanking.movements.it;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC-006: idempotency by messageId and by natural key; the statement never changes. */
class ProjectionIdempotencyIntegrationTest extends MovementsIntegrationTestSupport {

    private int movementRows(UUID entryId) {
        return jdbc.queryForObject("select count(*) from movement where entry_id = ?", Integer.class, entryId);
    }

    // AC-006-10
    @Test
    void sameLedgerMessageDeliveredThreeTimes_storesOneRow() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        UUID entry = UUID.randomUUID();
        String messageId = msgId();
        String json = ledgerJson(entry, number, owner, "DEPOSIT", "10.00", "ARS", "10.00", null, null, BASE);
        for (int i = 0; i < 3; i++) {
            send(ACCOUNTS_EVENTS, number, json, messageId, "LedgerEntryRecorded.v1");
        }
        awaitProcessed(deposit(number, owner, "1.00", "11.00", BASE.plusSeconds(1)));   // same key: processed after

        assertThat(movementRows(entry)).isEqualTo(1);
        assertThat(content(list(owner, null))).hasSize(2);
        assertThat(byEntry(content(list(owner, null)), entry).get("balanceAfter")).isEqualTo("10.00");
    }

    // AC-006-10
    @Test
    void sameEntryIdWithDifferentMessageId_changesNothing() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        UUID entry = UUID.randomUUID();
        awaitProcessed(ledger(entry, number, owner, "DEPOSIT", "10.00", "ARS", "10.00", "first", null, BASE));
        Map<String, Object> before = byEntry(content(list(owner, null)), entry);

        String again = ledger(entry, number, owner, "DEPOSIT", "10.00", "ARS", "10.00", "first", null, BASE);
        String different = ledger(entry, number, owner, "DEPOSIT", "99.00", "ARS", "99.00", "second", null, BASE);
        awaitProcessed(again, different);

        assertThat(movementRows(entry)).isEqualTo(1);
        assertThat(content(list(owner, null))).hasSize(1);
        assertThat(byEntry(content(list(owner, null)), entry)).isEqualTo(before);
        assertThat(totals(owner, null).getFirst().get("credits")).isEqualTo("10.00");
    }

    // AC-006-10
    @Test
    void sameAccountOpenedTwiceOrWithNewMessageId_keepsOneAccountView() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        UUID entry = UUID.randomUUID();
        String messageId = msgId();
        String json = accountOpenedJson(number, owner, "CAJA_AHORRO", "ARS", BASE);
        send(ACCOUNTS_EVENTS, number, json, messageId, "AccountOpened.v1");
        send(ACCOUNTS_EVENTS, number, json, messageId, "AccountOpened.v1");
        send(ACCOUNTS_EVENTS, number, accountOpenedJson(number, owner, "CUENTA_CORRIENTE", "ARS", BASE), msgId(),
                "AccountOpened.v1");
        awaitProcessed(ledger(entry, number, owner, "DEPOSIT", "10.00", "ARS", "10.00", null, null, BASE));

        assertThat(jdbc.queryForObject("select count(*) from account_view where account_number = ?",
                Integer.class, number)).isEqualTo(1);
        assertThat(byEntry(content(list(owner, null)), entry).get("accountType")).isEqualTo("CAJA_AHORRO");
        assertThat(content(list(owner, null))).hasSize(1);
    }

    // AC-006-10
    @Test
    void sameOutcomeTwiceOrWithNewMessageId_oneOutcomeAndStatementUnchanged() throws Exception {
        UUID owner = UUID.randomUUID();
        String source = newAccountNumber(), destination = newAccountNumber();
        UUID transferId = UUID.randomUUID();
        awaitProcessed(ledger(UUID.randomUUID(), source, owner, "TRANSFER_OUT", "5.00", "ARS", "95.00", null,
                transferId.toString(), BASE));
        String messageId = msgId();
        String json = transferCompletedJson(transferId, source, destination, "5.00", "ARS", BASE);
        send(TRANSFERS_EVENTS, transferId.toString(), json, messageId, "TransferCompleted.v1");
        send(TRANSFERS_EVENTS, transferId.toString(), json, messageId, "TransferCompleted.v1");
        String last = completed(transferId, source, destination, "5.00", "ARS");
        awaitProcessed(messageId, last);

        assertThat(jdbc.queryForObject("select count(*) from transfer_outcome where transfer_id = ?",
                Integer.class, transferId)).isEqualTo(1);
        List<Map<String, Object>> content = content(list(owner, null));
        assertThat(content).hasSize(1);
        @SuppressWarnings("unchecked")
        Map<String, Object> transfer = (Map<String, Object>) content.getFirst().get("transfer");
        assertThat(transfer.get("status")).isEqualTo("COMPLETED");
    }

    // AC-006-11
    @Test
    void summary_isExactPerCurrency_neverMixingArsAndUsd_andNotAffectedByDoubleRounding() throws Exception {
        UUID owner = UUID.randomUUID();
        String ars = newAccountNumber(), usd = newAccountNumber();
        List<String> messages = new java.util.ArrayList<>();
        for (int i = 0; i < 10; i++) {   // ten times 0.10 would be 0.99999.. with double
            messages.add(ledger(UUID.randomUUID(), ars, owner, "DEPOSIT", "0.10", "ARS", "0.10", null, null,
                    BASE.plusSeconds(i)));
        }
        for (int i = 0; i < 3; i++) {
            messages.add(ledger(UUID.randomUUID(), ars, owner, "WITHDRAWAL", "0.20", "ARS", "0.10", null, null,
                    BASE.plusSeconds(20 + i)));
        }
        messages.add(ledger(UUID.randomUUID(), usd, owner, "DEPOSIT", "5.00", "USD", "5.00", null, null, BASE));
        messages.add(ledger(UUID.randomUUID(), usd, owner, "WITHDRAWAL", "12.25", "USD", "0.00", null, null, BASE));
        awaitProcessed(messages.toArray(String[]::new));

        List<Map<String, Object>> totals = totals(owner, null);

        assertThat(totals).hasSize(2);
        assertThat(totals.get(0)).containsEntry("currency", "ARS").containsEntry("credits", "1.00")
                .containsEntry("debits", "0.60").containsEntry("net", "0.40");
        assertThat(((Number) totals.get(0).get("count")).intValue()).isEqualTo(13);
        assertThat(totals.get(1)).containsEntry("currency", "USD").containsEntry("credits", "5.00")
                .containsEntry("debits", "12.25").containsEntry("net", "-7.25");
        assertThat(((Number) totals.get(1).get("count")).intValue()).isEqualTo(2);
        // per-account filter
        assertThat(totals(owner, "accountNumber=" + usd)).hasSize(1);
        assertThat(totals(owner, "entryType=WITHDRAWAL").stream().map(m -> m.get("currency")).toList())
                .containsExactly("ARS", "USD");
    }

    // AC-006-11
    @Test
    void summary_withNoMovements_isEmptyTotals() throws Exception {
        UUID owner = UUID.randomUUID();
        var r = getJson("/api/movements/summary", owner);
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(r).get("totals")).isEqualTo(List.of());
        // the filter excludes everything
        awaitProcessed(deposit(newAccountNumber(), owner, "1.00", "1.00", BASE));
        assertThat(totals(owner, "entryType=WITHDRAWAL")).isEmpty();
        assertThat(totals(owner, "from=" + Instant.parse("2030-01-01T00:00:00Z"))).isEmpty();
    }

    // AC-006-11
    @Test
    void summary_withOnlyDebits_hasNegativeNet() throws Exception {
        UUID owner = UUID.randomUUID();
        awaitProcessed(ledger(UUID.randomUUID(), newAccountNumber(), owner, "WITHDRAWAL", "2.50", "ARS", "0.00",
                null, null, BASE));

        Map<String, Object> row = totals(owner, null).getFirst();
        assertThat(row).containsEntry("credits", "0.00").containsEntry("debits", "2.50")
                .containsEntry("net", "-2.50");
    }
}
