package com.homebanking.cards.it;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The closing job with a controllable Clock, the worked example through REST, statements (AC-016-05, 06). */
class CardsClosingIntegrationTest extends CardsIntegrationTestSupport {

    // AC-016-05: nothing before nextClosingAt; at it exactly one statement; a second run adds nothing
    @Test
    void closing_nothingBeforeNextClosingAt_exactlyOneStatementAtIt() throws Exception {
        CardRef card = newCard();
        buy(card, "1000.00", 1);

        closeAt(card.closingAt(1).minusMillis(1));
        assertThat(statementsOf(card)).isZero();
        assertThat(card(card).get("lastStatement")).isNull();

        closeAt(card.closingAt(1));
        assertThat(statementsOf(card)).isEqualTo(1);
        closing.closeDueStatements();
        closing.closeDueStatements();
        assertThat(statementsOf(card)).isEqualTo(1);
        Map<String, Object> view = card(card);
        assertThat(Instant.parse((String) view.get("nextClosingAt"))).isEqualTo(card.closingAt(2));
        assertThat(Instant.parse((String) view.get("currentPeriodStart"))).isEqualTo(card.closingAt(1));
        Map<String, Object> last = lastStatement(view);
        assertThat(last).containsOnlyKeys("number", "closingAt", "dueAt", "totalBalance", "minimumPayment",
                "paidSinceClosing", "outstanding", "minimumCovered");
        assertThat(last.get("number")).isEqualTo(1);
        assertThat(Instant.parse((String) last.get("closingAt"))).isEqualTo(card.closingAt(1));
        assertThat(Instant.parse((String) last.get("dueAt"))).isEqualTo(card.dueAt(1));
        assertThat(last.get("totalBalance")).isEqualTo("1000.00");
        assertThat(last.get("minimumPayment")).isEqualTo("1000.00");
        assertThat(last.get("paidSinceClosing")).isEqualTo("0.00");
        assertThat(last.get("outstanding")).isEqualTo("1000.00");
        assertThat(last.get("minimumCovered")).isEqualTo(false);
    }

    // AC-016-05: the statement body, frozen lines
    @Test
    void statement_hasTheDocumentedFieldsAndFrozenLines() throws Exception {
        CardRef card = newCard();
        Map<String, Object> purchase = buy(card, "900.00", 3);
        clock.advance(Duration.ofSeconds(2));
        buy(card, "50.00", 1);
        closeAt(card.closingAt(1));

        Map<String, Object> s = statement(card, 1);

        assertThat(s).containsOnlyKeys("cardId", "number", "periodStart", "closingAt", "dueAt", "previousBalance",
                "payments", "interest", "charges", "totalBalance", "minimumPayment", "lines");
        assertThat(Instant.parse((String) s.get("periodStart"))).isEqualTo(card.issuedAt());
        assertThat(Instant.parse((String) s.get("closingAt"))).isEqualTo(card.closingAt(1));
        assertThat(Instant.parse((String) s.get("dueAt"))).isEqualTo(card.dueAt(1));
        assertThat(s.get("previousBalance")).isEqualTo("0.00");
        assertThat(s.get("payments")).isEqualTo("0.00");
        assertThat(s.get("interest")).isEqualTo("0.00");
        assertThat(s.get("charges")).isEqualTo("350.00");
        assertThat(s.get("totalBalance")).isEqualTo("350.00");
        assertThat(s.get("minimumPayment")).isEqualTo("350.00");
        List<Map<String, Object>> lines = lines(s);
        assertThat(lines).hasSize(2);
        Map<String, Object> installment = lines.stream().filter(l -> purchase.get("id").equals(l.get("purchaseId")))
                .findFirst().orElseThrow();
        assertThat(installment.get("type")).isEqualTo("INSTALLMENT");
        assertThat(installment.get("amount")).isEqualTo("300.00");
        assertThat(installment.get("merchantName")).isEqualTo("Urban Market");
        assertThat(installment.get("merchantCategory")).isEqualTo("SUPERMARKET");
        assertThat(installment.get("installmentNumber")).isEqualTo(1);
        assertThat(installment.get("installments")).isEqualTo(3);
        // ordered by date
        List<Instant> dates = lines.stream().map(l -> Instant.parse((String) l.get("date"))).toList();
        assertThat(dates).isSorted();
        // frozen: later activity does not change statement 1
        clock.advance(Duration.ofSeconds(5));
        buy(card, "10.00", 1);
        payNow(card, "100.00");
        assertThat(statement(card, 1)).isEqualTo(s);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> lines(Map<String, Object> statement) {
        return (List<Map<String, Object>>) statement.get("lines");
    }

    // AC-016-05: installment k is billed in the (k-1)-th statement after the first, never twice
    @Test
    void closing_billsOneInstallmentPerStatement_inOrder_neverTwice() throws Exception {
        CardRef card = newCard();
        Map<String, Object> purchase = buy(card, "1000.00", 3);

        for (int n = 1; n <= 4; n++) {
            closeAt(card.closingAt(n));
        }

        assertThat(statement(card, 1).get("charges")).isEqualTo("333.33");
        assertThat(statement(card, 2).get("charges")).isEqualTo("333.33");
        assertThat(statement(card, 3).get("charges")).isEqualTo("333.34");
        assertThat(statement(card, 4).get("charges")).isEqualTo("0.00");
        Map<String, Object> listed = content(body(getJson("/api/cards/" + card.id() + "/purchases", card.owner())))
                .getFirst();
        assertThat(listed.get("billedInstallments")).isEqualTo(3);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) listed.get("installmentRows");
        assertThat(rows).extracting(r -> r.get("statementNumber")).containsExactly(1, 2, 3);
        assertThat(listed.get("id")).isEqualTo(purchase.get("id"));
        assertThat(card(card).get("unbilledAmount")).isEqualTo("0.00");
    }

    // AC-016-05: a purchase made after the closing date (job late) is billed in the next statement
    @Test
    void closing_aPurchaseAfterTheClosingDate_isBilledInTheNextStatement() throws Exception {
        CardRef card = newCard();
        buy(card, "100.00", 1);
        clockAt(card.closingAt(1).plusSeconds(60)); // the job did not run yet
        buy(card, "200.00", 1);

        closing.closeDueStatements();

        assertThat(statement(card, 1).get("charges")).isEqualTo("100.00");
        assertThat(Instant.parse((String) statement(card, 1).get("closingAt"))).isEqualTo(card.closingAt(1));
        closeAt(card.closingAt(2));
        assertThat(statement(card, 2).get("charges")).isEqualTo("200.00");
    }

    // AC-016-05: catch-up: one statement per run, each with the closing date it should have had
    @Test
    void closing_cardBehindSeveralCycles_catchesUpOneStatementPerRun() throws Exception {
        CardRef card = newCard();
        buy(card, "3000.00", 3);
        clockAt(card.closingAt(3).plusSeconds(1));

        closing.closeDueStatements();
        assertThat(statementsOf(card)).isEqualTo(1);
        closing.closeDueStatements();
        assertThat(statementsOf(card)).isEqualTo(2);
        closing.closeDueStatements();
        assertThat(statementsOf(card)).isEqualTo(3);
        closing.closeDueStatements();
        assertThat(statementsOf(card)).isEqualTo(3);

        for (int n = 1; n <= 3; n++) {
            Map<String, Object> s = statement(card, n);
            assertThat(Instant.parse((String) s.get("closingAt"))).isEqualTo(card.closingAt(n));
            assertThat(Instant.parse((String) s.get("dueAt"))).isEqualTo(card.dueAt(n));
            assertThat(Instant.parse((String) s.get("periodStart")))
                    .isEqualTo(n == 1 ? card.issuedAt() : card.closingAt(n - 1));
            assertThat(s.get("charges")).isEqualTo("1000.00");
        }
        assertThat(Instant.parse((String) card(card).get("nextClosingAt"))).isEqualTo(card.closingAt(4));
        assertDebtInvariant(card);
    }

    // AC-016-05: statements exist even without any activity, all zeros
    @Test
    void closing_withoutActivity_createsAnAllZeroStatement() throws Exception {
        CardRef card = newCard();

        closeAt(card.closingAt(1));

        Map<String, Object> s = statement(card, 1);
        for (String key : List.of("previousBalance", "payments", "interest", "charges", "totalBalance",
                "minimumPayment")) {
            assertThat(s.get(key)).as(key).isEqualTo("0.00");
        }
        assertThat(lines(s)).isEmpty();
        assertThat(lastStatement(card(card)).get("outstanding")).isEqualTo("0.00");
        assertThat(lastStatement(card(card)).get("minimumCovered")).isEqualTo(true);
    }

    // AC-016-05: the closing publishes nothing and writes no ledger entry
    @Test
    void closing_publishesNoMessage() throws Exception {
        CardRef card = newCard();
        buy(card, "1000.00", 1);
        awaitOutboxDrained();
        int outbox = outboxRows();

        closeAt(card.closingAt(2));
        closing.closeDueStatements();

        assertThat(statementsOf(card)).isEqualTo(2);
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-016-05: a card with a PENDING payment is skipped and closed later with the right dates
    @Test
    void closing_aCardWithAPendingPayment_isSkipped_thenClosedLaterWithTheRightDate() throws Exception {
        CardRef card = newCard();
        buy(card, "5000.00", 1);
        closeAt(card.closingAt(1));
        clockAt(card.closingAt(1).plus(HOUR));
        payNow(card, "1000.00"); // covers the minimum of statement 1: the card stays ACTIVE
        Pay pay = startPayment(card, "500.00"); // created inside period 2
        clockAt(card.closingAt(2).plus(HOUR)); // the second closing date is past, the reply never came

        closing.closeDueStatements();
        closing.closeDueStatements();

        assertThat(statementsOf(card)).as("skipped while PENDING").isEqualTo(1);
        assertThat(Instant.parse((String) card(card).get("nextClosingAt"))).isEqualTo(card.closingAt(2));
        // a purchase after the missed closing date must belong to the next statement
        buy(card, "70.00", 1);

        replyAndAwait(pay, "AccountDebited", null);
        closing.closeDueStatements();

        assertThat(statementsOf(card)).isEqualTo(2);
        Map<String, Object> s2 = statement(card, 2);
        assertThat(Instant.parse((String) s2.get("closingAt"))).isEqualTo(card.closingAt(2));
        assertThat(Instant.parse((String) s2.get("dueAt"))).isEqualTo(card.dueAt(2));
        assertThat(s2.get("payments")).isEqualTo("1500.00");
        assertThat(s2.get("charges")).isEqualTo("0.00");
        closeAt(card.closingAt(3).plus(HOUR));
        assertThat(statement(card, 3).get("charges")).isEqualTo("70.00");
        assertDebtInvariant(card);
    }

    // AC-016-05: a FAILED or REQUIRES_ATTENTION payment does not hold the closing back
    @Test
    void closing_aFailedOrGivenUpPayment_doesNotBlockTheClosing() throws Exception {
        CardRef failed = newCard();
        buy(failed, "5000.00", 1);
        closeAt(failed.closingAt(1));
        Pay failedPay = startPayment(failed, "1000.00");
        replyAndAwait(failedPay, "AccountDebitRejected", "INSUFFICIENT_FUNDS");

        CardRef attention = newCard();
        buy(attention, "5000.00", 1);
        closeAt(attention.closingAt(1));
        Pay attentionPay = startPayment(attention, "1000.00");
        for (int i = 1; i <= 5; i++) {
            clock.advance(Duration.ofSeconds(100));
            timeouts.resendDueCommands();
        }
        assertThat(paymentStatus(attentionPay.id())).isEqualTo("REQUIRES_ATTENTION");

        closeAt(later(failed.closingAt(2), attention.closingAt(2)));

        assertThat(statementsOf(failed)).isGreaterThanOrEqualTo(2);
        assertThat(statementsOf(attention)).isGreaterThanOrEqualTo(2);
    }

    // AC-016-06: the worked example through REST, every figure exact, the debt invariant after every step
    @Test
    void workedExample_throughRest_isExact() throws Exception {
        CardRef card = newCard();
        buy(card, "30000.00", 3);
        buy(card, "1500.00", 1);
        assertDebtInvariant(card);
        assertThat(card(card).get("debt")).isEqualTo("31500.00");

        // statement 1
        closeAt(card.closingAt(1));
        Map<String, Object> s1 = statement(card, 1);
        assertThat(s1.get("previousBalance")).isEqualTo("0.00");
        assertThat(s1.get("payments")).isEqualTo("0.00");
        assertThat(s1.get("interest")).isEqualTo("0.00");
        assertThat(s1.get("charges")).isEqualTo("11500.00");
        assertThat(s1.get("totalBalance")).isEqualTo("11500.00");
        assertThat(s1.get("minimumPayment")).isEqualTo("1150.00");
        Map<String, Object> view = card(card);
        assertThat(view.get("debt")).isEqualTo("31500.00");
        assertThat(view.get("availableCredit")).isEqualTo("468500.00");
        assertThat(view.get("unbilledAmount")).isEqualTo("20000.00");
        assertThat(view.get("status")).isEqualTo("ACTIVE");
        assertDebtInvariant(card);

        // 5000.00 before the due date
        clockAt(card.closingAt(1).plus(HOUR.multipliedBy(3)));
        payNow(card, "5000.00");
        view = card(card);
        assertThat(lastStatement(view).get("outstanding")).isEqualTo("6500.00");
        assertThat(lastStatement(view).get("paidSinceClosing")).isEqualTo("5000.00");
        assertThat(lastStatement(view).get("minimumCovered")).isEqualTo(true);
        assertThat(view.get("debt")).isEqualTo("26500.00");
        assertDebtInvariant(card);
        clockAt(card.dueAt(1).plus(HOUR));
        assertThat(card(card).get("status")).isEqualTo("ACTIVE");

        // statement 2
        closeAt(card.closingAt(2));
        Map<String, Object> s2 = statement(card, 2);
        assertThat(s2.get("previousBalance")).isEqualTo("11500.00");
        assertThat(s2.get("payments")).isEqualTo("5000.00");
        assertThat(s2.get("interest")).isEqualTo("433.33");
        assertThat(s2.get("charges")).isEqualTo("10000.00");
        assertThat(s2.get("totalBalance")).isEqualTo("16933.33");
        assertThat(s2.get("minimumPayment")).isEqualTo("1693.33");
        assertThat(lines(s2)).extracting(l -> l.get("type")).containsExactlyInAnyOrder("INSTALLMENT", "PAYMENT",
                "INTEREST");
        Map<String, Object> interestLine = lines(s2).stream().filter(l -> "INTEREST".equals(l.get("type")))
                .findFirst().orElseThrow();
        assertThat(interestLine.get("amount")).isEqualTo("433.33");
        assertThat(Instant.parse((String) interestLine.get("date"))).isEqualTo(card.closingAt(2));
        view = card(card);
        assertThat(view.get("debt")).isEqualTo("26933.33");
        assertThat(view.get("unbilledAmount")).isEqualTo("10000.00");
        assertThat(view.get("availableCredit")).isEqualTo("473066.67");
        assertDebtInvariant(card);

        // nothing paid by the due date of statement 2 -> BLOCKED
        clockAt(card.dueAt(2).minusSeconds(1));
        assertThat(card(card).get("status")).isEqualTo("ACTIVE");
        clockAt(card.dueAt(2));
        assertThat(card(card).get("status")).isEqualTo("BLOCKED");
        assertThat(lastStatement(card(card)).get("minimumCovered")).isEqualTo(false);
        MvcResult blocked = purchase(card, "urban-market", "10.00", 1);
        assertThat(status(blocked)).isEqualTo(422);
        assertThat(errorCode(blocked)).isEqualTo("CARD_BLOCKED");
        // payments are always allowed; 1693.33 -> ACTIVE again
        payNow(card, "1693.33");
        view = card(card);
        assertThat(view.get("status")).isEqualTo("ACTIVE");
        assertThat(view.get("debt")).isEqualTo("25240.00");
        assertThat(lastStatement(view).get("outstanding")).isEqualTo("15240.00");
        assertThat(lastStatement(view).get("minimumCovered")).isEqualTo(true);
        assertThat(status(purchase(card, "urban-market", "10.00", 1))).isEqualTo(201);
        assertDebtInvariant(card);
    }

    // AC-016-06: one cent short of the minimum keeps the card blocked
    @Test
    void status_minimumOneCentShort_staysBlocked_untilCovered() throws Exception {
        CardRef card = newCard();
        buy(card, "30000.00", 1);
        closeAt(card.closingAt(1)); // minimum 3000.00
        clockAt(card.closingAt(1).plus(HOUR));
        payNow(card, "2999.99");
        clockAt(card.dueAt(1));

        assertThat(card(card).get("status")).isEqualTo("BLOCKED");
        assertThat(errorCode(purchase(card, "urban-market", "1.00", 1))).isEqualTo("CARD_BLOCKED");
        payNow(card, "0.01");
        assertThat(card(card).get("status")).isEqualTo("ACTIVE");
    }

    // AC-016-06: the newest statement that fell due decides
    @Test
    void status_theNewestStatementDueDecides() throws Exception {
        CardRef card = newCard();
        buy(card, "20000.00", 1);
        closeAt(card.closingAt(1)); // minimum 2000.00
        clockAt(card.closingAt(1).plus(HOUR));
        payNow(card, "2000.00");
        clockAt(card.dueAt(1));
        assertThat(card(card).get("status")).isEqualTo("ACTIVE");

        closeAt(card.closingAt(2)); // total > 18000.00; minimum above what was paid after closing 2 (nothing)
        clockAt(card.dueAt(2));

        assertThat(card(card).get("status")).isEqualTo("BLOCKED");
        Map<String, Object> last = lastStatement(card(card));
        assertThat(last.get("number")).isEqualTo(2);
        assertThat(last.get("paidSinceClosing")).isEqualTo("0.00");
    }

    // AC-016-06: paying the full statement before the due date leaves no interest and a zero minimum
    @Test
    void paidInFull_beforeTheDueDate_nextStatementHasNoInterest() throws Exception {
        CardRef card = newCard();
        buy(card, "10000.00", 1);
        closeAt(card.closingAt(1));
        clockAt(card.closingAt(1).plus(HOUR));
        payNow(card, "10000.00");

        closeAt(card.closingAt(2));

        Map<String, Object> s2 = statement(card, 2);
        assertThat(s2.get("interest")).isEqualTo("0.00");
        assertThat(s2.get("totalBalance")).isEqualTo("0.00");
        assertThat(s2.get("minimumPayment")).isEqualTo("0.00");
        assertThat(card(card).get("debt")).isEqualTo("0.00");
        assertDebtInvariant(card);
    }

    // AC-016-06: interest example 10000.00 unpaid -> 666.67; a payment after the due date does not avoid it
    @Test
    void interest_isOnTheBalanceUnpaidAtTheDueDate_only() throws Exception {
        CardRef card = newCard();
        buy(card, "10000.00", 1);
        closeAt(card.closingAt(1));
        clockAt(card.dueAt(1).plus(HOUR)); // after the due date
        payNow(card, "2000.00");

        closeAt(card.closingAt(2));

        Map<String, Object> s2 = statement(card, 2);
        assertThat(s2.get("payments")).isEqualTo("2000.00");
        assertThat(s2.get("interest")).isEqualTo("666.67");
        assertThat(s2.get("totalBalance")).isEqualTo("8666.67");
        assertThat(card(card).get("debt")).isEqualTo("8666.67");
        assertDebtInvariant(card);
    }

    // AC-016-06: the minimum examples through closing (50000, 8000, 600)
    @Test
    void minimumPayment_examplesThroughTheClosing() throws Exception {
        for (String[] example : new String[][]{{"50000.00", "5000.00"}, {"8000.00", "1000.00"},
                {"600.00", "600.00"}}) {
            CardRef card = newCard();
            buy(card, example[0], 1);

            closeAt(card.closingAt(1));

            assertThat(statement(card, 1).get("minimumPayment")).as(example[0]).isEqualTo(example[1]);
        }
    }

    // AC-016-06: the debt never exceeds the limit through purchases, but interest may push it over; available stays >= 0
    @Test
    void availableCredit_neverNegative_whenInterestPushesTheDebtOverTheLimit() throws Exception {
        CardRef card = newCard();
        buy(card, "500000.00", 1);
        closeAt(card.closingAt(1));
        closeAt(card.closingAt(2)); // 500000.00 unpaid at the due date: interest 33333.33

        Map<String, Object> view = card(card);

        assertThat(view.get("debt")).isEqualTo("533333.33");
        assertThat(view.get("availableCredit")).isEqualTo("0.00");
        assertDebtInvariant(card);
    }

    // AC-016-05 / pagination: statements newest first, without lines; the detail with lines
    @Test
    void statements_areListedNewestFirstWithoutLines_andUnknownNumbersAre404() throws Exception {
        CardRef card = newCard();
        buy(card, "100.00", 1);
        for (int n = 1; n <= 3; n++) {
            closeAt(card.closingAt(n));
        }

        Map<String, Object> page = body(getJson("/api/cards/" + card.id() + "/statements?page=0&size=2",
                card.owner()));

        assertThat(page).containsOnlyKeys("content", "page", "size", "totalElements", "totalPages");
        assertThat(page.get("totalElements")).isEqualTo(3);
        assertThat(content(page)).extracting(s -> s.get("number")).containsExactly(3, 2);
        assertThat(content(page)).allSatisfy(s -> assertThat(s).doesNotContainKey("lines"));
        assertThat(content(body(getJson("/api/cards/" + card.id() + "/statements?page=1&size=2", card.owner()))))
                .extracting(s -> s.get("number")).containsExactly(1);
        for (String number : new String[]{"4", "0", "-1", "999", "abc"}) {
            MvcResult missing = getJson("/api/cards/" + card.id() + "/statements/" + number, card.owner());
            assertThat(status(missing)).as(number).isEqualTo(404);
            assertThat(errorCode(missing)).isEqualTo("STATEMENT_NOT_FOUND");
        }
    }

    // AC-016-05: the job processes the cards independently: one card's PENDING payment does not stop another
    @Test
    void closing_aSkippedCardDoesNotStopTheOthers() throws Exception {
        CardRef blocked = newCard();
        buy(blocked, "5000.00", 1);
        closeAt(blocked.closingAt(1));
        startPayment(blocked, "1000.00"); // stays PENDING
        CardRef free = newCard();
        buy(free, "100.00", 1);

        closeAt(later(blocked.closingAt(2), free.closingAt(1)));

        assertThat(statementsOf(blocked)).isEqualTo(1);
        assertThat(statementsOf(free)).isEqualTo(1);
    }

    private static Instant later(Instant a, Instant b) {
        return a.isAfter(b) ? a : b;
    }
}
