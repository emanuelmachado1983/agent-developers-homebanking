package com.homebanking.cards.it;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** Purchases: validation orders, amounts, installments, credit limit, concurrency (AC-016-03, AC-016-04). */
class CardsPurchaseIntegrationTest extends CardsIntegrationTestSupport {

    /** A card that is BLOCKED: 5000.00 billed, minimum 1000.00 not paid by the due date. */
    CardRef blockedCard() throws Exception {
        CardRef card = newCard();
        buy(card, "5000.00", 1);
        closeAt(card.closingAt(1));
        clockAt(card.dueAt(1).plus(HOUR));
        assertThat(card(card).get("status")).isEqualTo("BLOCKED");
        return card;
    }

    // AC-016-03
    @Test
    void purchase_valid_returns201WithTheInstallmentRows_andRaisesTheDebt() throws Exception {
        CardRef card = newCard();
        int outbox = outboxRows();

        MvcResult result = purchase(card, "pixel-store", "1000.00", 3);

        assertThat(status(result)).isEqualTo(201);
        Map<String, Object> purchase = body(result);
        assertThat(result.getResponse().getHeader("Location")).startsWith("/api/cards/" + card.id() + "/purchases");
        assertThat(purchase).containsOnlyKeys("id", "merchantId", "merchantName", "merchantCategory", "amount",
                "installments", "createdAt", "installmentRows");
        assertThat(purchase.get("merchantId")).isEqualTo("pixel-store");
        assertThat(purchase.get("merchantName")).isEqualTo("Pixel Store");
        assertThat(purchase.get("merchantCategory")).isEqualTo("ELECTRONICS");
        assertThat(purchase.get("amount")).isEqualTo("1000.00");
        assertThat(purchase.get("installments")).isEqualTo(3);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) purchase.get("installmentRows");
        assertThat(rows).extracting(r -> r.get("number")).containsExactly(1, 2, 3);
        assertThat(rows).extracting(r -> r.get("amount")).containsExactly("333.33", "333.33", "333.34");
        assertThat(rows).allSatisfy(r -> assertThat(r.get("statementNumber")).isNull());
        Map<String, Object> view = card(card);
        assertThat(view.get("debt")).isEqualTo("1000.00");
        assertThat(view.get("availableCredit")).isEqualTo("499000.00");
        assertThat(view.get("unbilledAmount")).isEqualTo("1000.00");
        // purchases are local: no message, no ledger entry
        assertThat(outboxRows()).isEqualTo(outbox);
        assertDebtInvariant(card);
    }

    // AC-016-04: every offered option, rows as the split says, sum = amount, through REST
    @ParameterizedTest
    @ValueSource(ints = {1, 3, 6, 12})
    void purchase_rowsAreTheSplit_andTheirSumIsTheAmount(int n) throws Exception {
        CardRef card = newCard();

        Map<String, Object> purchase = buy(card, "1234.57", n);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) purchase.get("installmentRows");
        assertThat(rows).hasSize(n);
        BigDecimal sum = rows.stream().map(r -> money(r.get("amount"))).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(sum).isEqualByComparingTo("1234.57");
    }

    // AC-016-04: the four examples of the spec, through REST
    @Test
    void purchase_theSpecSplitExamples_areExact() throws Exception {
        CardRef card = newCard();

        assertThat(rowAmounts(buy(card, "1000.00", 3))).containsExactly("333.33", "333.33", "333.34");
        assertThat(rowAmounts(buy(card, "100.00", 6))).containsExactly("16.67", "16.67", "16.67", "16.67", "16.67",
                "16.65");
        List<String> twelve = rowAmounts(buy(card, "500.00", 12));
        assertThat(twelve.subList(0, 11)).containsOnly("41.67");
        assertThat(twelve.get(11)).isEqualTo("41.63");
        assertThat(rowAmounts(buy(card, "250.00", 1))).containsExactly("250.00");
    }

    @SuppressWarnings("unchecked")
    private static List<String> rowAmounts(Map<String, Object> purchase) {
        return ((List<Map<String, Object>>) purchase.get("installmentRows")).stream()
                .map(r -> (String) r.get("amount")).toList();
    }

    // AC-016-03: formats the parser accepts
    @Test
    void purchase_amountWithoutDecimalsOrWithOne_isAcceptedAndNormalised() throws Exception {
        CardRef card = newCard();

        MvcResult integer = postJson("/api/cards/" + card.id() + "/purchases", card.owner(),
                purchaseBody("urban-market", "\"10\"", "1"));
        MvcResult oneDecimal = postJson("/api/cards/" + card.id() + "/purchases", card.owner(),
                purchaseBody("urban-market", "\"10.5\"", "1"));

        assertThat(status(integer)).isEqualTo(201);
        assertThat(body(integer).get("amount")).isEqualTo("10.00");
        assertThat(status(oneDecimal)).isEqualTo(201);
        assertThat(body(oneDecimal).get("amount")).isEqualTo("10.50");
    }

    // AC-016-03: bad amounts are 400 and change nothing
    @ParameterizedTest
    @ValueSource(strings = {"\"0\"", "\"0.00\"", "\"-1.00\"", "\"-0.01\"", "\"10.001\"", "\"abc\"", "\"\"", "\" \"",
            "10.50", "10", "null", "\"1000000.01\"", "\"99999999.00\"", "\"1e3\"", "\"1,000.00\"", "\"NaN\"",
            "true", "{}", "[]"})
    void purchase_invalidAmount_returns400AndChangesNothing(String amount) throws Exception {
        CardRef card = newCard();
        int outbox = outboxRows();

        MvcResult result = postJson("/api/cards/" + card.id() + "/purchases", card.owner(),
                purchaseBody("urban-market", amount, "1"));

        assertThat(status(result)).as(amount).isEqualTo(400);
        assertThat(errorCode(result)).isEqualTo("VALIDATION_ERROR");
        assertThat(jdbc.queryForObject("select count(*) from purchase where card_id = ?", Integer.class, card.id()))
                .isZero();
        assertThat(card(card).get("debt")).isEqualTo("0.00");
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-016-03: a missing amount
    @Test
    void purchase_missingFieldsOrNotJson_return400() throws Exception {
        CardRef card = newCard();
        String path = "/api/cards/" + card.id() + "/purchases";

        assertThat(status(postJson(path, card.owner(), purchaseBody("urban-market", null, "1")))).isEqualTo(400);
        assertThat(status(postJson(path, card.owner(), purchaseBody(null, "\"10.00\"", "1")))).isEqualTo(400);
        assertThat(status(postJson(path, card.owner(), purchaseBody("urban-market", "\"10.00\"", null))))
                .isEqualTo(400);
        assertThat(status(postJson(path, card.owner(), "not json"))).isEqualTo(400);
        assertThat(status(postJson(path, card.owner(), "{}"))).isEqualTo(400);
        assertThat(status(postJson(path, card.owner(), purchaseBody("   ", "\"10.00\"", "1")))).isEqualTo(400);
    }

    // AC-016-03: installments must be a JSON integer
    @ParameterizedTest
    @ValueSource(strings = {"\"3\"", "3.5", "3.0", "null", "true", "\"abc\""})
    void purchase_installmentsNotAnInteger_returns400(String installments) throws Exception {
        CardRef card = newCard();

        MvcResult result = postJson("/api/cards/" + card.id() + "/purchases", card.owner(),
                purchaseBody("urban-market", "\"10.00\"", installments));

        assertThat(status(result)).as(installments).isEqualTo(400);
        assertThat(errorCode(result)).isEqualTo("VALIDATION_ERROR");
    }

    // AC-016-03: installments not offered -> 422
    @ParameterizedTest
    @ValueSource(ints = {0, 2, 4, 5, 9, 24, 36})
    void purchase_installmentsNotOffered_returns422(int installments) throws Exception {
        CardRef card = newCard();

        MvcResult result = purchase(card, "urban-market", "10.00", installments);

        assertThat(status(result)).as("n=" + installments).isEqualTo(422);
        assertThat(errorCode(result)).isEqualTo("INSTALLMENTS_NOT_OFFERED");
        assertThat(card(card).get("debt")).isEqualTo("0.00");
    }

    // AC-016-03: unknown merchant -> 422
    @ParameterizedTest
    @ValueSource(strings = {"nobody", "URBAN-MARKET", "urban-market ", "x"})
    void purchase_unknownMerchant_returns422(String merchant) throws Exception {
        CardRef card = newCard();

        MvcResult result = purchase(card, merchant, "10.00", 1);

        assertThat(status(result)).as(merchant).isEqualTo(422);
        assertThat(errorCode(result)).isEqualTo("MERCHANT_NOT_FOUND");
    }

    // AC-016-03: validation order 1 -> 6
    @Test
    void purchase_validationOrder_isBodyCardMerchantInstallmentsBlockedCredit() throws Exception {
        CardRef ok = newCard();
        CardRef blocked = blockedCard();
        UUID unknownCard = UUID.randomUUID();
        UUID someone = UUID.randomUUID();

        // 1 body before the card
        MvcResult bodyFirst = postJson("/api/cards/" + unknownCard + "/purchases", someone,
                purchaseBody("nobody", "\"abc\"", "5"));
        assertThat(status(bodyFirst)).isEqualTo(400);
        // 2 card before the merchant (unknown card, and another user's card)
        MvcResult cardFirst = postJson("/api/cards/" + unknownCard + "/purchases", someone,
                purchaseBody("nobody", "\"10.00\"", "5"));
        assertThat(status(cardFirst)).isEqualTo(404);
        assertThat(errorCode(cardFirst)).isEqualTo("CARD_NOT_FOUND");
        MvcResult notOwned = postJson("/api/cards/" + ok.id() + "/purchases", someone,
                purchaseBody("nobody", "\"10.00\"", "5"));
        assertThat(status(notOwned)).isEqualTo(404);
        assertThat(errorBody(notOwned)).isEqualTo(errorBody(cardFirst));
        // 3 merchant before the installments
        MvcResult merchantFirst = purchase(blocked, "nobody", "900000.00", 5);
        assertThat(status(merchantFirst)).isEqualTo(422);
        assertThat(errorCode(merchantFirst)).isEqualTo("MERCHANT_NOT_FOUND");
        // 4 installments before blocked
        MvcResult installmentsFirst = purchase(blocked, "urban-market", "900000.00", 5);
        assertThat(errorCode(installmentsFirst)).isEqualTo("INSTALLMENTS_NOT_OFFERED");
        // 5 blocked before the credit
        MvcResult blockedFirst = purchase(blocked, "urban-market", "900000.00", 1);
        assertThat(status(blockedFirst)).isEqualTo(422);
        assertThat(errorCode(blockedFirst)).isEqualTo("CARD_BLOCKED");
        // 6 credit
        MvcResult credit = purchase(ok, "urban-market", "500000.01", 1);
        assertThat(status(credit)).isEqualTo(422);
        assertThat(errorCode(credit)).isEqualTo("INSUFFICIENT_CREDIT");
    }

    // AC-016-03: exactly the available credit is accepted, one cent more is rejected
    @Test
    void purchase_exactlyTheAvailableCredit_isAccepted_oneCentMoreIsRejected() throws Exception {
        CardRef card = newCard();
        CardRef other = newCard();
        buy(card, "100000.00", 1);

        MvcResult over = purchase(card, "urban-market", "400000.01", 1);
        MvcResult exact = purchase(card, "urban-market", "400000.00", 12);
        MvcResult nothingLeft = purchase(card, "urban-market", "0.01", 1);

        assertThat(status(over)).isEqualTo(422);
        assertThat(errorCode(over)).isEqualTo("INSUFFICIENT_CREDIT");
        assertThat(status(exact)).isEqualTo(201);
        Map<String, Object> view = card(card);
        assertThat(view.get("debt")).isEqualTo("500000.00");
        assertThat(view.get("availableCredit")).isEqualTo("0.00");
        assertThat(status(nothingLeft)).isEqualTo(422);
        assertThat(errorCode(nothingLeft)).isEqualTo("INSUFFICIENT_CREDIT");
        // an untouched card: limit + 1 cent
        assertThat(errorCode(purchase(other, "urban-market", "500000.01", 1))).isEqualTo("INSUFFICIENT_CREDIT");
        assertThat(status(purchase(other, "urban-market", "500000.00", 1))).isEqualTo(201);
        assertDebtInvariant(card);
    }

    // AC-016-03: 1000000.00 passes the format check and is a credit rejection, never a 500
    @Test
    void purchase_ofTheCommandMaximum_isAnInsufficientCredit422() throws Exception {
        CardRef card = newCard();

        MvcResult result = purchase(card, "urban-market", "1000000.00", 1);

        assertThat(status(result)).isEqualTo(422);
        assertThat(errorCode(result)).isEqualTo("INSUFFICIENT_CREDIT");
    }

    // AC-016-03: a blocked card rejects purchases and changes nothing
    @Test
    void purchase_onABlockedCard_returns422CardBlocked() throws Exception {
        CardRef card = blockedCard();
        Object debt = card(card).get("debt");

        MvcResult result = purchase(card, "urban-market", "10.00", 1);

        assertThat(status(result)).isEqualTo(422);
        assertThat(errorCode(result)).isEqualTo("CARD_BLOCKED");
        assertThat(card(card).get("debt")).isEqualTo(debt);
    }

    // AC-016-03: two parallel purchases that together exceed the available credit -> exactly one 201
    @Test
    void purchase_twoParallelOnesExceedingTheCreditTogether_exactlyOne201() throws Exception {
        for (int round = 0; round < 3; round++) {
            CardRef card = newCard();
            List<Integer> statuses = parallelPurchases(card, 2, "300000.00");

            assertThat(statuses).as("round " + round).containsExactlyInAnyOrder(201, 422);
            Map<String, Object> view = card(card);
            assertThat(view.get("debt")).isEqualTo("300000.00");
            assertThat(view.get("availableCredit")).isEqualTo("200000.00");
            assertThat(jdbc.queryForObject("select count(*) from purchase where card_id = ?", Integer.class,
                    card.id())).isEqualTo(1);
            assertDebtInvariant(card);
        }
    }

    // AC-016-03: many parallel purchases never exceed the limit and nothing is lost
    @Test
    void purchase_manyParallel_neverExceedTheLimit_andNoLostUpdate() throws Exception {
        CardRef card = newCard();

        List<Integer> statuses = parallelPurchases(card, 8, "150000.00");

        assertThat(statuses.stream().filter(s -> s == 201).count()).isEqualTo(3);
        assertThat(statuses.stream().filter(s -> s == 422).count()).isEqualTo(5);
        Map<String, Object> view = card(card);
        assertThat(view.get("debt")).isEqualTo("450000.00");
        assertThat(view.get("availableCredit")).isEqualTo("50000.00");
        assertThat(debtInDb(card)).isEqualByComparingTo("450000.00");
        assertThat(jdbc.queryForObject("select sum(amount) from purchase where card_id = ?", BigDecimal.class,
                card.id())).isEqualByComparingTo("450000.00");
        assertDebtInvariant(card);
    }

    private List<Integer> parallelPurchases(CardRef card, int threads, String amount) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return status(purchase(card, "urban-market", amount, 1));
                }));
            }
            ready.await();
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : futures) {
                statuses.add(f.get());
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    // AC-016-04: a tiny amount in many installments is rejected (< n x 1.00), never a 5xx nor a negative installment
    @Test
    void purchase_tinyAmountInManyInstallments_isRejectedAndNeverNegative() throws Exception {
        for (String amount : List.of("0.01", "0.05", "0.07", "0.11", "11.99")) {
            CardRef card = newCard();

            MvcResult result = purchase(card, "urban-market", amount, 12);

            assertThat(status(result)).as(amount).isEqualTo(422);
            assertThat(errorCode(result)).as(amount).isEqualTo("AMOUNT_TOO_LOW_FOR_INSTALLMENTS");
            assertThat(card(card).get("debt")).isEqualTo("0.00");
            assertThat(jdbc.queryForObject("select count(*) from purchase where card_id = ?", Integer.class,
                    card.id())).isZero();
        }
    }

    // AC-016-04: exactly n x 1.00 is accepted, every installment is 1.00
    @ParameterizedTest
    @ValueSource(ints = {3, 6, 12})
    void purchase_exactlyOneUnitPerInstallment_isAccepted(int n) throws Exception {
        CardRef card = newCard();

        MvcResult result = purchase(card, "urban-market", n + ".00", n);

        assertThat(status(result)).isEqualTo(201);
        assertThat(rowAmounts(body(result))).hasSize(n).containsOnly("1.00");
        assertThat(card(card).get("debt")).isEqualTo(n + ".00");
    }

    // AC-016-04: one cent less than n x 1.00 -> 422
    @ParameterizedTest
    @ValueSource(ints = {3, 6, 12})
    void purchase_oneCentBelowOneUnitPerInstallment_returns422(int n) throws Exception {
        CardRef card = newCard();
        String amount = new BigDecimal(n).subtract(new BigDecimal("0.01")).toPlainString();

        MvcResult result = purchase(card, "urban-market", amount, n);

        assertThat(status(result)).isEqualTo(422);
        assertThat(errorCode(result)).isEqualTo("AMOUNT_TOO_LOW_FOR_INSTALLMENTS");
        assertThat(card(card).get("debt")).isEqualTo("0.00");
    }

    // AC-016-03: a single payment keeps the "> 0" rule
    @Test
    void purchase_singlePaymentOfOneCent_isAccepted() throws Exception {
        CardRef card = newCard();

        assertThat(status(purchase(card, "urban-market", "0.01", 1))).isEqualTo(201);
    }

    // AC-016-03: AMOUNT_TOO_LOW comes after INSTALLMENTS_NOT_OFFERED and before CARD_BLOCKED
    @Test
    void purchase_amountTooLow_orderVersusInstallmentsNotOfferedAndBlocked() throws Exception {
        CardRef ok = newCard();
        CardRef blocked = blockedCard();

        assertThat(errorCode(purchase(ok, "urban-market", "1.00", 5))).isEqualTo("INSTALLMENTS_NOT_OFFERED");
        MvcResult tooLow = purchase(blocked, "urban-market", "2.00", 3);
        assertThat(status(tooLow)).isEqualTo(422);
        assertThat(errorCode(tooLow)).isEqualTo("AMOUNT_TOO_LOW_FOR_INSTALLMENTS");
        assertThat(errorCode(purchase(blocked, "urban-market", "3.00", 3))).isEqualTo("CARD_BLOCKED");
    }

    // AC-016-03: the merchant name is copied at purchase time
    @Test
    void purchase_copiesTheMerchantName() throws Exception {
        CardRef card = newCard();
        buy(card, "10.00", 1);

        assertThat(jdbc.queryForObject("select merchant_name from purchase where card_id = ?", String.class,
                card.id())).isEqualTo("Urban Market");
    }

    // AC-016-03: the list, newest first, with the page shape and billedInstallments
    @Test
    void listPurchases_isNewestFirst_paginated_withBilledInstallments() throws Exception {
        CardRef card = newCard();
        List<String> ids = new ArrayList<>();
        for (String amount : List.of("10.00", "20.00", "30.00")) {
            clock.advance(Duration.ofSeconds(1));
            ids.add((String) buy(card, amount, 3).get("id"));
        }

        Map<String, Object> page = body(getJson("/api/cards/" + card.id() + "/purchases?page=0&size=2",
                card.owner()));

        assertThat(page).containsOnlyKeys("content", "page", "size", "totalElements", "totalPages");
        assertThat(page.get("totalElements")).isEqualTo(3);
        assertThat(page.get("totalPages")).isEqualTo(2);
        assertThat(page.get("size")).isEqualTo(2);
        assertThat(content(page)).extracting(p -> p.get("id")).containsExactly(ids.get(2), ids.get(1));
        assertThat(content(page).getFirst()).containsKeys("billedInstallments", "installmentRows", "merchantName");
        assertThat(content(page).getFirst().get("billedInstallments")).isEqualTo(0);
        Map<String, Object> second = body(getJson("/api/cards/" + card.id() + "/purchases?page=1&size=2",
                card.owner()));
        assertThat(content(second)).extracting(p -> p.get("id")).containsExactly(ids.get(0));

        closeAt(card.closingAt(1));
        Map<String, Object> afterClose = body(getJson("/api/cards/" + card.id() + "/purchases", card.owner()));
        assertThat(content(afterClose)).allSatisfy(p -> assertThat(p.get("billedInstallments")).isEqualTo(1));
    }

    // AC-016-03: size is limited to 100
    @Test
    void listPurchases_sizeAbove100_isNeverServedAsMoreThan100() throws Exception {
        CardRef card = newCard();

        MvcResult result = getJson("/api/cards/" + card.id() + "/purchases?size=1000", card.owner());

        if (status(result) == 200) {
            assertThat((Integer) body(result).get("size")).isLessThanOrEqualTo(100);
        } else {
            assertThat(status(result)).isEqualTo(400);
        }
        assertThat(status(getJson("/api/cards/" + card.id() + "/purchases?page=-1", card.owner()))).isEqualTo(400);
        assertThat(status(getJson("/api/cards/" + card.id() + "/purchases?size=0", card.owner()))).isEqualTo(400);
    }
}
