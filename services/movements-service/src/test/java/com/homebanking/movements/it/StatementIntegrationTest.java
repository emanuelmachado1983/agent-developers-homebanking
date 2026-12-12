package com.homebanking.movements.it;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC-006: the statement endpoints (GET /api/movements) fed by LedgerEntryRecorded / AccountOpened events. */
class StatementIntegrationTest extends MovementsIntegrationTestSupport {

    private static Instant t(int hours) {
        return BASE.plus(Duration.ofHours(hours));
    }

    // AC-006-01
    @Test
    void ledgerEntryRecorded_appearsInOwnersStatementWithEveryDtoField() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        UUID entryId = UUID.randomUUID();
        String m1 = openAccount(number, owner, "CAJA_AHORRO", "ARS");
        String m2 = ledger(entryId, number, owner, "DEPOSIT", "100.50", "ARS", "100.50", "Sueldo", null,
                Instant.parse("2026-12-12T14:03:22.104Z"));
        UUID wId = UUID.randomUUID();
        String m3 = ledger(wId, number, owner, "WITHDRAWAL", "5.10", "ARS", "95.40", null, null,
                Instant.parse("2026-12-12T14:04:00Z"));
        UUID whole = UUID.randomUUID();
        String m4 = ledger(whole, number, owner, "DEPOSIT", "5.00", "ARS", "100.40", null, null,
                Instant.parse("2026-12-12T14:05:00Z"));
        awaitProcessed(m1, m2, m3, m4);

        Map<String, Object> page = list(owner, null);

        assertThat(page).containsKeys("content", "page", "size", "totalElements", "totalPages");
        assertThat(((Number) page.get("page")).intValue()).isZero();
        assertThat(((Number) page.get("size")).intValue()).isEqualTo(20);
        assertThat(((Number) page.get("totalElements")).intValue()).isEqualTo(3);
        assertThat(((Number) page.get("totalPages")).intValue()).isEqualTo(1);
        Map<String, Object> dep = byEntry(content(page), entryId);
        assertThat(dep.get("accountNumber")).isEqualTo(number);
        assertThat(dep.get("accountType")).isEqualTo("CAJA_AHORRO");
        assertThat(dep.get("currency")).isEqualTo("ARS");
        assertThat(dep.get("entryType")).isEqualTo("DEPOSIT");
        assertThat(dep.get("direction")).isEqualTo("CREDIT");
        assertThat(dep.get("amount")).isEqualTo("100.50");
        assertThat(dep.get("balanceAfter")).isEqualTo("100.50");
        assertThat(dep.get("description")).isEqualTo("Sueldo");
        assertThat(Instant.parse((String) dep.get("recordedAt"))).isEqualTo(Instant.parse("2026-12-12T14:03:22.104Z"));
        assertThat(dep).containsKey("transfer");
        assertThat(dep.get("transfer")).isNull();
        Map<String, Object> wd = byEntry(content(page), wId);
        assertThat(wd.get("direction")).isEqualTo("DEBIT");
        assertThat(wd.get("amount")).isEqualTo("5.10");
        assertThat(wd.get("balanceAfter")).isEqualTo("95.40");
        assertThat(byEntry(content(page), whole).get("amount")).isEqualTo("5.00");
    }

    // AC-006-01
    @Test
    void direction_isDerivedFromEntryType() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        Map<String, String> expected = Map.of("DEPOSIT", "CREDIT", "TRANSFER_IN", "CREDIT",
                "TRANSFER_REVERSAL", "CREDIT", "WITHDRAWAL", "DEBIT", "TRANSFER_OUT", "DEBIT");
        Map<String, UUID> ids = new java.util.HashMap<>();
        List<String> messages = new ArrayList<>();
        int i = 0;
        for (String type : expected.keySet()) {
            UUID id = UUID.randomUUID();
            ids.put(type, id);
            String reference = type.startsWith("TRANSFER") ? UUID.randomUUID().toString() : null;
            messages.add(ledger(id, number, owner, type, "1.00", "ARS", "10.00", null, reference, t(i++)));
        }
        awaitProcessed(messages.toArray(String[]::new));

        List<Map<String, Object>> content = content(list(owner, null));

        assertThat(content).hasSize(5);
        expected.forEach((type, direction) -> {
            Map<String, Object> m = byEntry(content, ids.get(type));
            assertThat(m.get("entryType")).isEqualTo(type);
            assertThat(m.get("direction")).as(type).isEqualTo(direction);
        });
    }

    // AC-006-02
    @Test
    void userWithArsAndUsdAccounts_seesBothInOneListNewestFirst() throws Exception {
        UUID owner = UUID.randomUUID();
        String ars = newAccountNumber();
        String usd = newAccountNumber();
        UUID e1 = UUID.randomUUID(), e2 = UUID.randomUUID(), e3 = UUID.randomUUID(), e4 = UUID.randomUUID();
        String a = openAccount(ars, owner, "CAJA_AHORRO", "ARS");
        String b = openAccount(usd, owner, "CAJA_AHORRO", "USD");
        String c = ledger(e1, ars, owner, "DEPOSIT", "100.00", "ARS", "100.00", null, null, t(1));
        String d = ledger(e2, usd, owner, "DEPOSIT", "50.00", "USD", "50.00", null, null, t(2));
        String e = ledger(e3, ars, owner, "WITHDRAWAL", "10.00", "ARS", "90.00", null, null, t(3));
        String f = ledger(e4, usd, owner, "WITHDRAWAL", "5.00", "USD", "45.00", null, null, t(4));
        awaitProcessed(a, b, c, d, e, f);

        List<Map<String, Object>> content = content(list(owner, null));

        assertThat(content).extracting(m -> m.get("entryId"))
                .containsExactly(e4.toString(), e3.toString(), e2.toString(), e1.toString());
        assertThat(content).extracting(m -> m.get("currency")).containsExactly("USD", "ARS", "USD", "ARS");
        assertThat(content).extracting(m -> m.get("accountNumber")).containsExactly(usd, ars, usd, ars);
    }

    // AC-006-03
    @Test
    void anotherUsersMovements_areNeverVisibleInListSummaryOrAccountFilter() throws Exception {
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        String aliceAcc = newAccountNumber();
        String bobAcc = newAccountNumber();
        String a = openAccount(aliceAcc, alice, "CAJA_AHORRO", "ARS");
        String b = openAccount(bobAcc, bob, "CAJA_AHORRO", "ARS");
        UUID aliceEntry = UUID.randomUUID();
        String c = ledger(aliceEntry, aliceAcc, alice, "DEPOSIT", "100.00", "ARS", "100.00", "alice secret", null, t(1));
        String d = ledger(UUID.randomUUID(), bobAcc, bob, "DEPOSIT", "7.00", "ARS", "7.00", "bob only", null, t(2));
        awaitProcessed(a, b, c, d);

        MvcResult bobList = getJson("/api/movements", bob);
        MvcResult bobSummary = getJson("/api/movements/summary", bob);
        assertThat(content(body(bobList))).hasSize(1);
        assertThat(bobList.getResponse().getContentAsString()).doesNotContain(aliceAcc, "alice secret",
                aliceEntry.toString(), alice.toString());
        assertThat(bobList.getResponse().getContentAsString()).doesNotContain(bob.toString()).doesNotContain("ownerId");
        assertThat(bobSummary.getResponse().getContentAsString()).contains("\"credits\":\"7.00\"")
                .doesNotContain("100.00");

        // another user's account -> 404 identical to a missing one
        MvcResult foreign = getJson("/api/movements?accountNumber=" + aliceAcc, bob);
        MvcResult missing = getJson("/api/movements?accountNumber=" + newAccountNumber(), bob);
        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(foreign.getResponse().getContentAsString()).isEqualTo(missing.getResponse().getContentAsString());
        assertThat(body(foreign).get("errorCode")).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(foreign.getResponse().getContentType()).contains("application/problem+json");
        assertThat(getJson("/api/movements/summary?accountNumber=" + aliceAcc, bob).getResponse().getStatus())
                .isEqualTo(404);

        // a user with no data at all sees an empty statement
        assertThat(content(list(UUID.randomUUID(), null))).isEmpty();
    }

    // AC-006-03
    @Test
    void accountFilter_isOwnedByMovementEvenWithoutAccountView() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        awaitProcessed(deposit(number, owner, "10.00", "10.00", t(1)));

        assertThat(content(list(owner, "accountNumber=" + number))).hasSize(1);
        assertThat(getJson("/api/movements?accountNumber=" + number, UUID.randomUUID()).getResponse().getStatus())
                .isEqualTo(404);
    }

    // AC-006-03
    @Test
    void accountFilter_ofOwnedAccountWithoutMovements_isEmptyNot404() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        awaitProcessed(openAccount(number, owner, "CAJA_AHORRO", "ARS"));

        assertThat(content(list(owner, "accountNumber=" + number))).isEmpty();
        assertThat(getJson("/api/movements?accountNumber=" + number, UUID.randomUUID()).getResponse().getStatus())
                .isEqualTo(404);
    }

    // AC-006-04
    @Test
    void filters_workAloneAndCombined_withHalfOpenRange() throws Exception {
        UUID owner = UUID.randomUUID();
        String a = newAccountNumber();
        String b = newAccountNumber();
        UUID aDep0 = UUID.randomUUID(), aWd1 = UUID.randomUUID(), aDep2 = UUID.randomUUID();
        UUID bDep1 = UUID.randomUUID(), bWd3 = UUID.randomUUID();
        awaitProcessed(
                ledger(aDep0, a, owner, "DEPOSIT", "10.00", "ARS", "10.00", null, null, t(0)),
                ledger(aWd1, a, owner, "WITHDRAWAL", "1.00", "ARS", "9.00", null, null, t(1)),
                ledger(aDep2, a, owner, "DEPOSIT", "10.00", "ARS", "19.00", null, null, t(2)),
                ledger(bDep1, b, owner, "DEPOSIT", "20.00", "ARS", "20.00", null, null, t(1)),
                ledger(bWd3, b, owner, "WITHDRAWAL", "2.00", "ARS", "18.00", null, null, t(3)));

        assertThat(ids(owner, "accountNumber=" + a)).containsExactlyInAnyOrder(aDep0, aWd1, aDep2);
        assertThat(ids(owner, "accountNumber=" + b)).containsExactlyInAnyOrder(bDep1, bWd3);
        // from alone: a movement exactly at 'from' is included
        assertThat(ids(owner, "from=" + t(1))).containsExactlyInAnyOrder(aWd1, aDep2, bDep1, bWd3);
        // to alone: a movement exactly at 'to' is not included
        assertThat(ids(owner, "to=" + t(2))).containsExactlyInAnyOrder(aDep0, aWd1, bDep1);
        assertThat(ids(owner, "from=" + t(1) + "&to=" + t(2))).containsExactlyInAnyOrder(aWd1, bDep1);
        assertThat(ids(owner, "entryType=DEPOSIT")).containsExactlyInAnyOrder(aDep0, aDep2, bDep1);
        assertThat(ids(owner, "entryType=DEPOSIT&entryType=WITHDRAWAL")).hasSize(5);
        assertThat(ids(owner, "entryType=WITHDRAWAL")).containsExactlyInAnyOrder(aWd1, bWd3);
        assertThat(ids(owner, "accountNumber=" + a + "&from=" + t(1) + "&entryType=DEPOSIT"))
                .containsExactly(aDep2);
        assertThat(ids(owner, "accountNumber=" + b + "&from=" + t(0) + "&to=" + t(3) + "&entryType=DEPOSIT"
                + "&entryType=WITHDRAWAL")).containsExactly(bDep1);
        assertThat(ids(owner, "from=" + t(10))).isEmpty();
        // the summary uses the same filters
        List<Map<String, Object>> totals = totals(owner, "from=" + t(1) + "&to=" + t(3) + "&entryType=DEPOSIT");
        assertThat(totals).hasSize(1);
        assertThat(((Number) totals.getFirst().get("count")).intValue()).isEqualTo(2);
        assertThat(totals.getFirst().get("credits")).isEqualTo("30.00");
    }

    private Set<UUID> ids(UUID owner, String query) throws Exception {
        Set<UUID> ids = new HashSet<>();
        content(list(owner, query + (query.contains("size=") ? "" : "&size=100")))
                .forEach(m -> ids.add(UUID.fromString((String) m.get("entryId"))));
        return ids;
    }

    // AC-006-05
    @Test
    void invalidQueryParams_return400ValidationErrorWithErrors() throws Exception {
        UUID owner = UUID.randomUUID();
        Map<String, String> cases = new java.util.LinkedHashMap<>();
        cases.put("from=" + t(2) + "&to=" + t(1), "from");
        cases.put("from=" + t(1) + "&to=" + t(1), "from");
        cases.put("from=2026-12-12", "from");
        cases.put("to=2026-12-12", "to");
        cases.put("from=yesterday", "from");
        cases.put("entryType=BOGUS", "entryType");
        cases.put("entryType=DEPOSIT&entryType=BOGUS", "entryType");
        cases.put("size=0", "size");
        cases.put("size=-3", "size");
        cases.put("page=-1", "page");
        for (var entry : cases.entrySet()) {
            MvcResult r = getJson("/api/movements?" + entry.getKey(), owner);
            assertThat(r.getResponse().getStatus()).as(entry.getKey()).isEqualTo(400);
            Map<String, Object> body = body(r);
            assertThat(body.get("errorCode")).as(entry.getKey()).isEqualTo("VALIDATION_ERROR");
            assertThat(r.getResponse().getContentType()).contains("application/problem+json");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> errors = (List<Map<String, Object>>) body.get("errors");
            assertThat(errors).as(entry.getKey()).isNotEmpty();
            assertThat(errors).extracting(e -> e.get("field")).contains(entry.getValue());
        }
        // summary has the same params and errors
        for (String query : List.of("from=" + t(2) + "&to=" + t(1), "from=2026-12-12", "entryType=BOGUS")) {
            MvcResult r = getJson("/api/movements/summary?" + query, owner);
            assertThat(r.getResponse().getStatus()).as(query).isEqualTo(400);
            assertThat(body(r).get("errorCode")).isEqualTo("VALIDATION_ERROR");
        }
    }

    // AC-006-05
    @Test
    void size500_isCappedAt100() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        awaitProcessed(deposit(number, owner, "1.00", "1.00", t(1)));

        Map<String, Object> page = list(owner, "size=500");

        assertThat(((Number) page.get("size")).intValue()).isEqualTo(100);
        assertThat(content(page)).hasSize(1);
        assertThat(((Number) list(owner, "size=100").get("size")).intValue()).isEqualTo(100);
        assertThat(((Number) list(owner, "size=1").get("size")).intValue()).isEqualTo(1);
    }

    // AC-006-06
    @Test
    void paging_45movements_pagesOf20_20_5_noRepeatNoGapEvenWithEqualRecordedAt() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        Set<UUID> sent = new HashSet<>();
        List<String> messages = new ArrayList<>();
        for (int i = 0; i < 45; i++) {
            UUID id = UUID.randomUUID();
            sent.add(id);
            // groups of 5 movements share the same recordedAt
            messages.add(ledger(id, number, owner, "DEPOSIT", "1.00", "ARS", (i + 1) + ".00", null, null,
                    BASE.plusSeconds(i / 5)));
        }
        awaitProcessed(messages.toArray(String[]::new));

        List<Map<String, Object>> all = new ArrayList<>();
        int[] expectedSizes = {20, 20, 5, 0};
        for (int p = 0; p < 4; p++) {
            Map<String, Object> page = list(owner, "size=20&page=" + p);
            assertThat(((Number) page.get("totalElements")).intValue()).isEqualTo(45);
            assertThat(((Number) page.get("totalPages")).intValue()).isEqualTo(3);
            assertThat(((Number) page.get("page")).intValue()).isEqualTo(p);
            assertThat(content(page)).hasSize(expectedSizes[p]);
            all.addAll(content(page));
        }
        assertThat(all).extracting(m -> UUID.fromString((String) m.get("entryId")))
                .doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(sent);
        List<Instant> times = all.stream().map(m -> Instant.parse((String) m.get("recordedAt"))).toList();
        for (int i = 1; i < times.size(); i++) {
            assertThat(times.get(i)).isBeforeOrEqualTo(times.get(i - 1));
        }
        // deterministic: asking again gives the same order
        List<Object> again = new ArrayList<>();
        for (int p = 0; p < 3; p++) {
            content(list(owner, "size=20&page=" + p)).forEach(m -> again.add(m.get("entryId")));
        }
        assertThat(again).containsExactlyElementsOf(all.stream().map(m -> m.get("entryId")).toList());
    }

    // AC-006-06
    @Test
    void paging_withEveryMovementAtTheSameInstant_neverOverlapsOrSkips() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        Set<UUID> sent = new HashSet<>();
        List<String> messages = new ArrayList<>();
        for (int i = 0; i < 45; i++) {
            UUID id = UUID.randomUUID();
            sent.add(id);
            messages.add(ledger(id, number, owner, "DEPOSIT", "1.00", "ARS", "1.00", null, null, BASE));
        }
        awaitProcessed(messages.toArray(String[]::new));

        List<Object> seen = new ArrayList<>();
        for (int p = 0; p < 3; p++) {
            content(list(owner, "size=20&page=" + p)).forEach(m -> seen.add(m.get("entryId")));
        }
        assertThat(seen).hasSize(45).doesNotHaveDuplicates();
        assertThat(seen).containsExactlyInAnyOrderElementsOf(sent.stream().map(UUID::toString).toList());
    }

    // AC-006-14
    @Test
    void movementWithoutAccountOpened_hasNullAccountType_andFillsInWhenItArrives() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        UUID entry = UUID.randomUUID();
        awaitProcessed(ledger(entry, number, owner, "DEPOSIT", "10.00", "ARS", "10.00", null, null, t(1)));

        Map<String, Object> before = byEntry(content(list(owner, null)), entry);
        assertThat(before).containsKey("accountType");
        assertThat(before.get("accountType")).isNull();

        awaitProcessed(send(ACCOUNTS_EVENTS, number,
                accountOpenedJson(number, owner, "CUENTA_CORRIENTE", "ARS", t(0)), msgId(), "AccountOpened.v1"));

        assertThat(byEntry(content(list(owner, null)), entry).get("accountType")).isEqualTo("CUENTA_CORRIENTE");
    }

    // AC-006-14
    @Test
    void accountOpenedOfAnotherOwnerWithSameNumber_doesNotGiveATypeToTheMovement() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        String number = newAccountNumber();
        UUID entry = UUID.randomUUID();
        awaitProcessed(
                ledger(entry, number, owner, "DEPOSIT", "10.00", "ARS", "10.00", null, null, t(1)),
                openAccount(number, other, "CUENTA_CORRIENTE", "ARS"));

        assertThat(byEntry(content(list(owner, null)), entry).get("accountType")).isNull();
        // the other (number, owner) pair has no movements: not found / empty for the owner of the movement
        assertThat(content(list(other, null))).isEmpty();
    }

    // AC-006-15
    @Test
    void missingUserHeader_returns401() throws Exception {
        for (String path : List.of("/api/movements", "/api/movements/summary", "/api/movements?size=5")) {
            MvcResult r = getJson(path, null);
            assertThat(r.getResponse().getStatus()).as(path).isEqualTo(401);
            assertThat(body(r).get("errorCode")).isEqualTo("UNAUTHORIZED");
            assertThat(r.getResponse().getContentType()).contains("application/problem+json");
        }
    }
}
