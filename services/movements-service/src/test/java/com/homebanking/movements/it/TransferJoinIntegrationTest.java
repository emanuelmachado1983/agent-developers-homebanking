package com.homebanking.movements.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** SPEC-006: the join of movements and transfer outcomes at query time, whichever order the events arrive in. */
@ExtendWith(OutputCaptureExtension.class)
class TransferJoinIntegrationTest extends MovementsIntegrationTestSupport {

    /** Two users, one ARS account each. */
    record Pair(UUID sender, UUID receiver, String source, String destination, UUID transferId) {
    }

    Pair pair() {
        return new Pair(UUID.randomUUID(), UUID.randomUUID(), newAccountNumber(), newAccountNumber(),
                UUID.randomUUID());
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> transfer(Map<String, Object> movement) {
        return (Map<String, Object>) movement.get("transfer");
    }

    Map<String, Object> only(UUID user, String entryType) throws Exception {
        List<Map<String, Object>> found = content(list(user, "entryType=" + entryType)).stream().toList();
        assertThat(found).hasSize(1);
        return found.getFirst();
    }

    void assertCompleted(Pair p) throws Exception {
        Map<String, Object> out = only(p.sender(), "TRANSFER_OUT");
        assertThat(transfer(out).get("status")).isEqualTo("COMPLETED");
        assertThat(transfer(out).get("counterpartyAccountNumber")).isEqualTo(p.destination());
        assertThat(transfer(out).get("transferId")).isEqualTo(p.transferId().toString());
        Map<String, Object> in = only(p.receiver(), "TRANSFER_IN");
        assertThat(transfer(in).get("status")).isEqualTo("COMPLETED");
        assertThat(transfer(in).get("counterpartyAccountNumber")).isEqualTo(p.source());
        assertThat(transfer(in).get("transferId")).isEqualTo(p.transferId().toString());
    }

    // AC-006-07
    @Test
    void transferCompleted_outcomeAfterMovements_bothSidesCompletedWithCounterparty() throws Exception {
        Pair p = pair();
        String a = ledger(UUID.randomUUID(), p.source(), p.sender(), "TRANSFER_OUT", "150.00", "ARS", "850.00",
                "Alquiler", p.transferId().toString(), BASE);
        String b = ledger(UUID.randomUUID(), p.destination(), p.receiver(), "TRANSFER_IN", "150.00", "ARS", "150.00",
                "Alquiler", p.transferId().toString(), BASE);
        awaitProcessed(a, b);
        // before the outcome: in progress
        assertThat(transfer(only(p.sender(), "TRANSFER_OUT")).get("status")).isEqualTo("IN_PROGRESS");

        awaitProcessed(completed(p.transferId(), p.source(), p.destination(), "150.00", "ARS"));

        assertCompleted(p);
    }

    // AC-006-07
    @Test
    void transferCompleted_outcomeBeforeMovements_bothSidesCompletedWithCounterparty() throws Exception {
        Pair p = pair();
        awaitProcessed(completed(p.transferId(), p.source(), p.destination(), "150.00", "ARS"));
        String a = ledger(UUID.randomUUID(), p.source(), p.sender(), "TRANSFER_OUT", "150.00", "ARS", "850.00",
                "Alquiler", p.transferId().toString(), BASE);
        String b = ledger(UUID.randomUUID(), p.destination(), p.receiver(), "TRANSFER_IN", "150.00", "ARS", "150.00",
                "Alquiler", p.transferId().toString(), BASE);
        awaitProcessed(a, b);

        assertCompleted(p);
        // no transfer block for plain deposits of the same users
        awaitProcessed(deposit(p.source(), p.sender(), "1.00", "851.00", BASE.plusSeconds(5)));
        assertThat(content(list(p.sender(), "entryType=DEPOSIT")).getFirst().get("transfer")).isNull();
    }

    // AC-006-08
    @Test
    void transferFailedWithCompensation_senderSeesOutAndReversalBothFailed_summaryNetsToZero() throws Exception {
        Pair p = pair();
        UUID out = UUID.randomUUID(), reversal = UUID.randomUUID();
        String a = ledger(out, p.source(), p.sender(), "TRANSFER_OUT", "75.25", "ARS", "924.75", "x",
                p.transferId().toString(), BASE);
        String b = ledger(reversal, p.source(), p.sender(), "TRANSFER_REVERSAL", "75.25", "ARS", "1000.00", "x",
                p.transferId().toString(), BASE.plusSeconds(1));
        String c = failed(p.transferId(), p.source(), p.destination(), "75.25", "ARS", true);
        awaitProcessed(a, b, c);

        MvcResult list = getJson("/api/movements?accountNumber=" + p.source(), p.sender());
        List<Map<String, Object>> content = content(body(list));
        assertThat(content).hasSize(2);
        for (UUID id : List.of(out, reversal)) {
            Map<String, Object> m = byEntry(content, id);
            assertThat(transfer(m).get("status")).isEqualTo("FAILED");
            assertThat(transfer(m).get("counterpartyAccountNumber")).isEqualTo(p.destination());
        }
        assertThat(byEntry(content, out).get("direction")).isEqualTo("DEBIT");
        assertThat(byEntry(content, reversal).get("direction")).isEqualTo("CREDIT");
        List<Map<String, Object>> totals = totals(p.sender(), null);
        assertThat(totals).hasSize(1);
        assertThat(totals.getFirst().get("credits")).isEqualTo("75.25");
        assertThat(totals.getFirst().get("debits")).isEqualTo("75.25");
        assertThat(totals.getFirst().get("net")).isEqualTo("0.00");
        assertThat(((Number) totals.getFirst().get("count")).intValue()).isEqualTo(2);
        // no failure reason anywhere (D-004-10)
        String summary = getJson("/api/movements/summary", p.sender()).getResponse().getContentAsString();
        assertThat(list.getResponse().getContentAsString()).doesNotContain("reason", "INSUFFICIENT");
        assertThat(summary).doesNotContain("reason", "INSUFFICIENT");
        assertThat(jdbc.queryForList("select * from transfer_outcome").toString()).doesNotContain("INSUFFICIENT");
    }

    // AC-006-09
    @Test
    void transferWithoutOutcome_isInProgressWithNullCounterparty_thenCompletedWhenOutcomeArrives() throws Exception {
        Pair p = pair();
        awaitProcessed(ledger(UUID.randomUUID(), p.source(), p.sender(), "TRANSFER_OUT", "20.00", "ARS", "80.00",
                null, p.transferId().toString(), BASE));

        Map<String, Object> before = only(p.sender(), "TRANSFER_OUT");
        assertThat(transfer(before)).isNotNull();
        assertThat(transfer(before).get("status")).isEqualTo("IN_PROGRESS");
        assertThat(transfer(before)).containsKey("counterpartyAccountNumber");
        assertThat(transfer(before).get("counterpartyAccountNumber")).isNull();
        assertThat(transfer(before).get("transferId")).isEqualTo(p.transferId().toString());

        awaitProcessed(completed(p.transferId(), p.source(), p.destination(), "20.00", "ARS"));

        Map<String, Object> after = only(p.sender(), "TRANSFER_OUT");
        assertThat(after.get("entryId")).isEqualTo(before.get("entryId"));
        assertThat(transfer(after).get("status")).isEqualTo("COMPLETED");
        assertThat(transfer(after).get("counterpartyAccountNumber")).isEqualTo(p.destination());
    }

    // AC-006-07
    @Test
    void transferReversalCounterparty_isTheDestination() throws Exception {
        Pair p = pair();
        awaitProcessed(
                ledger(UUID.randomUUID(), p.source(), p.sender(), "TRANSFER_REVERSAL", "20.00", "ARS", "100.00",
                        null, p.transferId().toString(), BASE),
                failed(p.transferId(), p.source(), p.destination(), "20.00", "ARS", true));

        Map<String, Object> m = only(p.sender(), "TRANSFER_REVERSAL");
        assertThat(transfer(m).get("counterpartyAccountNumber")).isEqualTo(p.destination());
        assertThat(transfer(m).get("status")).isEqualTo("FAILED");
    }

    // AC-006-07 (users never see other users' transfers through the join)
    @Test
    void outcomeOfAnotherUsersTransfer_doesNotLeakIntoOtherStatements() throws Exception {
        Pair p = pair();
        awaitProcessed(completed(p.transferId(), p.source(), p.destination(), "20.00", "ARS"));
        UUID stranger = UUID.randomUUID();

        assertThat(content(list(stranger, null))).isEmpty();
        assertThat(totals(stranger, null)).isEmpty();
    }

    // Spec: a contradicting outcome is a WARN, keeps the first, is neither an error nor DLT.
    @Test
    void contradictingOutcome_keepsTheFirstLogsWarnAndDoesNotGoToDlt(CapturedOutput output) throws Exception {
        KafkaTestConsumer dlt = consumer(TRANSFERS_DLT);
        Pair p = pair();
        awaitProcessed(ledger(UUID.randomUUID(), p.source(), p.sender(), "TRANSFER_OUT", "20.00", "ARS", "80.00",
                null, p.transferId().toString(), BASE));
        awaitProcessed(completed(p.transferId(), p.source(), p.destination(), "20.00", "ARS"));

        String contradicting = failed(p.transferId(), p.source(), p.destination(), "20.00", "ARS", true);
        awaitProcessed(contradicting);

        assertThat(transfer(only(p.sender(), "TRANSFER_OUT")).get("status")).isEqualTo("COMPLETED");
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(output.getAll())
                .containsPattern("WARN.*" + p.transferId()));
        dlt.drainToEnd();
        assertThat(dlt.records()).noneMatch(r -> p.transferId().toString().equals(r.key()));
    }

    // Spec: same in the other direction (FAILED first, then COMPLETED).
    @Test
    void contradictingOutcome_failedThenCompleted_keepsFailed() throws Exception {
        Pair p = pair();
        awaitProcessed(ledger(UUID.randomUUID(), p.source(), p.sender(), "TRANSFER_REVERSAL", "20.00", "ARS",
                "100.00", null, p.transferId().toString(), BASE));
        awaitProcessed(failed(p.transferId(), p.source(), p.destination(), "20.00", "ARS", true));
        awaitProcessed(completed(p.transferId(), p.source(), p.destination(), "20.00", "ARS"));

        assertThat(transfer(only(p.sender(), "TRANSFER_REVERSAL")).get("status")).isEqualTo("FAILED");
    }

    // AC-006-12
    @Test
    void replayedScenario_newestBalanceAfterEqualsSumOfCreditsMinusDebitsPerAccount() throws Exception {
        UUID u1 = UUID.randomUUID(), u2 = UUID.randomUUID();
        String a1 = newAccountNumber(), a2 = newAccountNumber();
        UUID t1 = UUID.randomUUID(), t2 = UUID.randomUUID();
        List<String> messages = new java.util.ArrayList<>();
        // outcomes first, to show order independence
        messages.add(completed(t1, a1, a2, "150.00", "ARS"));
        messages.add(failed(t2, a1, a2, "100.00", "ARS", true));
        messages.add(openAccount(a1, u1, "CAJA_AHORRO", "ARS"));
        messages.add(openAccount(a2, u2, "CAJA_AHORRO", "ARS"));
        Instant t = BASE;
        // simulated accounts-service ledger (balance starts at 0.00)
        messages.add(ledger(UUID.randomUUID(), a1, u1, "DEPOSIT", "1000.00", "ARS", "1000.00", null, null, t));
        messages.add(ledger(UUID.randomUUID(), a2, u2, "DEPOSIT", "500.00", "ARS", "500.00", null, null,
                t.plusSeconds(1)));
        messages.add(ledger(UUID.randomUUID(), a1, u1, "WITHDRAWAL", "200.50", "ARS", "799.50", null, null,
                t.plusSeconds(2)));
        messages.add(ledger(UUID.randomUUID(), a1, u1, "TRANSFER_OUT", "150.00", "ARS", "649.50", null,
                t1.toString(), t.plusSeconds(3)));
        messages.add(ledger(UUID.randomUUID(), a2, u2, "TRANSFER_IN", "150.00", "ARS", "650.00", null,
                t1.toString(), t.plusSeconds(3)));
        messages.add(ledger(UUID.randomUUID(), a1, u1, "TRANSFER_OUT", "100.00", "ARS", "549.50", null,
                t2.toString(), t.plusSeconds(4)));
        messages.add(ledger(UUID.randomUUID(), a1, u1, "TRANSFER_REVERSAL", "100.00", "ARS", "649.50", null,
                t2.toString(), t.plusSeconds(5)));
        awaitProcessed(messages.toArray(String[]::new));

        assertThat(consistent(u1, a1)).isEqualTo("649.50");
        assertThat(consistent(u2, a2)).isEqualTo("650.00");
    }

    /** Asserts newest balanceAfter == credits - debits; returns that balance. */
    private String consistent(UUID user, String account) throws Exception {
        List<Map<String, Object>> content = content(list(user, "accountNumber=" + account + "&size=100"));
        java.math.BigDecimal sum = java.math.BigDecimal.ZERO;
        for (Map<String, Object> m : content) {
            java.math.BigDecimal amount = dec(m.get("amount"));
            sum = "CREDIT".equals(m.get("direction")) ? sum.add(amount) : sum.subtract(amount);
        }
        assertThat(dec(content.getFirst().get("balanceAfter"))).isEqualByComparingTo(sum);
        return (String) content.getFirst().get("balanceAfter");
    }
}
