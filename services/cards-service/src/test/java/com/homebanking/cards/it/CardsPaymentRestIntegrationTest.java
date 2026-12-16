package com.homebanking.cards.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** Card payments: the POST, its validation order, amounts, message contract and queries (AC-016-07, AC-016-08). */
class CardsPaymentRestIntegrationTest extends CardsIntegrationTestSupport {

    /** A card with one closed statement of {@code amount} (outstanding = amount); the clock is inside period 2. */
    CardRef cardWithStatement(String amount) throws Exception {
        CardRef card = newCard();
        buy(card, amount, 1);
        closeAt(card.closingAt(1));
        clockAt(card.closingAt(1).plus(HOUR));
        return card;
    }

    // AC-016-07
    @Test
    void validPost_returns202WithLocation_savesPending_andSendsExactlyOneDebitCommand() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        CardRef card = cardWithStatement("5000.00");
        String corr = UUID.randomUUID().toString();

        MvcResult result = postPayment(card, card.owner(), corr, paymentBody(card.account(), "\"1150.00\""));

        assertThat(status(result)).isEqualTo(202);
        Map<String, Object> accepted = body(result);
        assertThat(accepted).containsOnlyKeys("id", "status");
        assertThat(accepted.get("status")).isEqualTo("PENDING");
        UUID id = UUID.fromString((String) accepted.get("id"));
        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/api/cards/" + card.id() + "/payments/" + id);
        Pay pay = new Pay(id, card, card.account(), corr);
        assertThat(paymentStatus(id)).isEqualTo("PENDING");
        assertThat(stepAttempts(id)).isEqualTo(1);

        List<ConsumerRecord<String, String>> sent = settledRecords(commands, pay);
        assertThat(sent).hasSize(1);
        ConsumerRecord<String, String> command = sent.getFirst();
        assertThat(command.key()).isEqualTo(card.account());
        Map<String, Object> payload = json(command.value());
        assertThat(payload).containsOnlyKeys("operationId", "sagaId", "accountNumber", "requestedBy", "amount",
                "currency", "entryType", "description");
        assertThat(payload.get("operationId")).isEqualTo(op(id).toString());
        assertThat(payload.get("sagaId")).isEqualTo(id.toString());
        assertThat(payload.get("accountNumber")).isEqualTo(card.account());
        assertThat(payload.get("requestedBy")).isEqualTo(card.owner().toString());
        assertThat(payload.get("amount")).isEqualTo("1150.00");
        assertThat(payload.get("currency")).isEqualTo("ARS");
        assertThat(payload.get("entryType")).isEqualTo("CARD_PAYMENT");
        String last4 = jdbc.queryForObject("select last4 from card where id = ?", String.class, card.id());
        assertThat(payload.get("description")).isEqualTo("Card payment •••• " + last4);
        Map<String, String> headers = KafkaTestConsumer.headers(command);
        assertThat(headers.get("messageType")).isEqualTo("DebitAccount.v1");
        assertThat(headers.get("messageId")).isNotBlank();
        assertThat(headers.get("correlationId")).isEqualTo(corr);
        assertThat(headers.get("causationId")).isEqualTo(id.toString());
        assertThat(Instant.parse(headers.get("occurredAt"))).isNotNull();
        assertThat(headers.get("replyTo")).isEqualTo(REPLIES);
        // nothing else was produced for it, and the card is untouched while PENDING
        assertThat(jdbc.queryForList("select distinct message_type from outbox_message where payload like ?",
                String.class, "%" + id + "%")).containsExactly("DebitAccount.v1");
        assertThat(card(card).get("debt")).isEqualTo("5000.00");
    }

    // AC-016-07: the payment view
    @Test
    void getPayment_returnsTheDocumentedBody_withoutSagaInternals() throws Exception {
        CardRef card = cardWithStatement("5000.00");
        Pay pay = startPayment(card, "100.00");

        Map<String, Object> view = paymentView(pay);

        assertThat(view).containsOnlyKeys("id", "cardId", "accountNumber", "amount", "status", "failureReason",
                "createdAt", "completedAt");
        assertThat(view.get("id")).isEqualTo(pay.id().toString());
        assertThat(view.get("cardId")).isEqualTo(card.id().toString());
        assertThat(view.get("accountNumber")).isEqualTo(card.account());
        assertThat(view.get("amount")).isEqualTo("100.00");
        assertThat(view.get("status")).isEqualTo("PENDING");
        assertThat(view.get("failureReason")).isNull();
        assertThat(view.get("completedAt")).isNull();
        assertThat(Instant.parse((String) view.get("createdAt"))).isEqualTo(clock.instant());
    }

    // AC-016-08: amounts
    @ParameterizedTest
    @ValueSource(strings = {"\"0\"", "\"0.00\"", "\"-1.00\"", "\"10.001\"", "\"abc\"", "\"\"", "10.50", "null",
            "\"1000000.01\"", "\"1e2\""})
    void invalidAmount_returns400AndPublishesNothing(String amount) throws Exception {
        CardRef card = cardWithStatement("5000.00");
        int payments = count("card_payment");
        int outbox = outboxRows();

        MvcResult result = postPayment(card, card.owner(), null, paymentBody(card.account(), amount));

        assertThat(status(result)).as(amount).isEqualTo(400);
        assertThat(errorCode(result)).isEqualTo("VALIDATION_ERROR");
        assertThat(count("card_payment")).isEqualTo(payments);
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-016-08
    @Test
    void missingFieldsOrNotJson_return400() throws Exception {
        CardRef card = cardWithStatement("5000.00");

        assertThat(status(postPayment(card, card.owner(), null, "{\"amount\":\"10.00\"}"))).isEqualTo(400);
        assertThat(status(postPayment(card, card.owner(), null, "{\"accountNumber\":\"" + card.account() + "\"}")))
                .isEqualTo(400);
        assertThat(status(postPayment(card, card.owner(), null, "not json"))).isEqualTo(400);
        assertThat(status(postPayment(card, card.owner(), null, "{\"accountNumber\":\"\",\"amount\":\"10.00\"}")))
                .isEqualTo(400);
    }

    // AC-016-08: validation order 1 -> 7
    @Test
    void validationOrder_isBodyCardAccountCurrencyPendingNothingToPayExceeds() throws Exception {
        CardRef noStatement = newCard();
        CardRef card = cardWithStatement("1000.00");
        UUID usdOwner = card.owner();
        String usd = openAccount(usdOwner, "USD");
        UUID unknownCard = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        String strangerUsd = openAccount(stranger, "USD");

        // 1 body before everything
        MvcResult one = postJson("/api/cards/" + unknownCard + "/payments", stranger, paymentBody("nope", "\"abc\""));
        assertThat(status(one)).isEqualTo(400);
        // 2 card before the account (unknown, and another user's card)
        MvcResult two = postJson("/api/cards/" + unknownCard + "/payments", stranger,
                paymentBody("9999999999", "\"10.00\""));
        assertThat(status(two)).isEqualTo(404);
        assertThat(errorCode(two)).isEqualTo("CARD_NOT_FOUND");
        MvcResult notMyCard = postJson("/api/cards/" + card.id() + "/payments", stranger,
                paymentBody(strangerUsd, "\"10.00\""));
        assertThat(status(notMyCard)).isEqualTo(404);
        assertThat(errorBody(notMyCard)).isEqualTo(errorBody(two));
        // 3 account (missing, or another user's - USD or not) before the currency
        MvcResult missing = postPayment(card, card.owner(), null, paymentBody("9999999999", "\"10.00\""));
        MvcResult notOwned = postPayment(card, card.owner(), null, paymentBody(strangerUsd, "\"10.00\""));
        assertThat(status(missing)).isEqualTo(404);
        assertThat(status(notOwned)).isEqualTo(404);
        assertThat(errorCode(missing)).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(errorBody(notOwned)).isEqualTo(errorBody(missing));
        // 4 currency before the pending payment: start a payment, then use the USD account
        Pay pending = startPayment(card, "100.00");
        MvcResult currency = postPayment(card, card.owner(), null, paymentBody(usd, "\"10.00\""));
        assertThat(status(currency)).isEqualTo(422);
        assertThat(errorCode(currency)).isEqualTo("CURRENCY_NOT_SUPPORTED");
        // 5 pending before nothing-to-pay / exceeds
        MvcResult pendingExceeds = postPayment(card, card.owner(), null, paymentBody(card.account(), "\"999999.00\""));
        assertThat(status(pendingExceeds)).isEqualTo(409);
        assertThat(errorCode(pendingExceeds)).isEqualTo("PAYMENT_IN_PROGRESS");
        replyAndAwait(pending, "AccountDebitRejected", "INSUFFICIENT_FUNDS");
        // 6 nothing to pay before exceeds: a card without statement, and a statement paid in full
        MvcResult noStmt = postPayment(noStatement, noStatement.owner(), null,
                paymentBody(noStatement.account(), "\"100.00\""));
        assertThat(status(noStmt)).isEqualTo(422);
        assertThat(errorCode(noStmt)).isEqualTo("NOTHING_TO_PAY");
        payNow(card, "1000.00");
        MvcResult paid = postPayment(card, card.owner(), null, paymentBody(card.account(), "\"999999.00\""));
        assertThat(status(paid)).isEqualTo(422);
        assertThat(errorCode(paid)).isEqualTo("NOTHING_TO_PAY");
    }

    // AC-016-08: exactly the outstanding is accepted, one cent above is not
    @Test
    void amount_exactlyTheOutstanding_isAccepted_oneCentAboveIsRejected() throws Exception {
        CardRef card = cardWithStatement("1000.00");
        int outbox = outboxRows();

        MvcResult over = postPayment(card, card.owner(), null, paymentBody(card.account(), "\"1000.01\""));
        assertThat(status(over)).isEqualTo(422);
        assertThat(errorCode(over)).isEqualTo("PAYMENT_EXCEEDS_BALANCE");
        assertThat(outboxRows()).isEqualTo(outbox);
        assertThat(jdbc.queryForObject("select count(*) from card_payment where card_id = ?", Integer.class,
                card.id())).isZero();
        Pay exact = startPayment(card, "1000.00");
        replyAndAwait(exact, "AccountDebited", null);

        MvcResult again = postPayment(card, card.owner(), null, paymentBody(card.account(), "\"0.01\""));
        assertThat(status(again)).isEqualTo(422);
        assertThat(errorCode(again)).isEqualTo("NOTHING_TO_PAY");
    }

    // AC-016-08: the outstanding is lowered by COMPLETED payments only
    @Test
    void outstanding_isLoweredByCompletedPaymentsOnly() throws Exception {
        CardRef card = cardWithStatement("1000.00");
        Pay failed = startPayment(card, "300.00");
        replyAndAwait(failed, "AccountDebitRejected", "INSUFFICIENT_FUNDS");
        assertThat(lastStatement(card(card)).get("outstanding")).isEqualTo("1000.00");
        payNow(card, "400.00");

        assertThat(lastStatement(card(card)).get("outstanding")).isEqualTo("600.00");
        MvcResult over = postPayment(card, card.owner(), null, paymentBody(card.account(), "\"600.01\""));
        assertThat(errorCode(over)).isEqualTo("PAYMENT_EXCEEDS_BALANCE");
        assertThat(status(postPayment(card, card.owner(), null, paymentBody(card.account(), "\"600.00\""))))
                .isEqualTo(202);
    }

    // AC-016-08: one payment in flight per card; other final states do not block
    @Test
    void pendingPayment_blocksANewOne_butFinalAndRequiresAttentionOnesDoNot() throws Exception {
        CardRef card = cardWithStatement("5000.00");
        Pay first = startPayment(card, "100.00");

        MvcResult second = postPayment(card, card.owner(), null, paymentBody(card.account(), "\"100.00\""));
        assertThat(status(second)).isEqualTo(409);
        assertThat(errorCode(second)).isEqualTo("PAYMENT_IN_PROGRESS");

        // REQUIRES_ATTENTION does not block
        for (int i = 0; i < 5; i++) {
            clock.advance(Duration.ofSeconds(100));
            timeouts.resendDueCommands();
        }
        assertThat(paymentStatus(first.id())).isEqualTo("REQUIRES_ATTENTION");
        Pay third = startPayment(card, "100.00");
        // FAILED does not block
        replyAndAwait(third, "AccountDebitRejected", "INSUFFICIENT_FUNDS");
        Pay fourth = startPayment(card, "100.00");
        // COMPLETED does not block
        replyAndAwait(fourth, "AccountDebited", null);
        startPayment(card, "100.00");
    }

    // AC-016-08: two parallel payments of the same card -> exactly one 202
    @Test
    void parallelPayments_ofTheSameCard_exactlyOneIsAccepted() throws Exception {
        CardRef card = cardWithStatement("5000.00");
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return status(postPayment(card, card.owner(), null, paymentBody(card.account(), "\"100.00\"")));
                }));
            }
            ready.await();
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : futures) {
                statuses.add(f.get());
            }

            assertThat(statuses).containsOnlyOnce(202);
            assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(threads - 1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select count(*) from card_payment where card_id = ?", Integer.class,
                card.id())).isEqualTo(1);
        assertThat(debitCommands(jdbc.queryForObject("select id from card_payment where card_id = ?", UUID.class,
                card.id()))).isEqualTo(1);
    }

    // AC-016-08: a payment can be made from any ARS account of the caller, not only the first
    @Test
    void payment_fromAnotherArsAccountOfTheCaller_isAccepted() throws Exception {
        CardRef card = cardWithStatement("5000.00");
        String second = openAccount(card.owner(), "ARS");

        Pay pay = startPayment(card, second, "100.00");

        assertThat(paymentView(pay).get("accountNumber")).isEqualTo(second);
    }

    // AC-016-07: the list of payments, newest first, paginated
    @Test
    void listPayments_isNewestFirst_andPaginated() throws Exception {
        CardRef card = cardWithStatement("5000.00");
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            clock.advance(Duration.ofSeconds(1));
            Pay pay = startPayment(card, "10.00");
            ids.add(pay.id().toString());
            replyAndAwait(pay, "AccountDebited", null);
        }

        Map<String, Object> page = body(getJson("/api/cards/" + card.id() + "/payments?page=0&size=2", card.owner()));

        assertThat(page).containsOnlyKeys("content", "page", "size", "totalElements", "totalPages");
        assertThat(page.get("totalElements")).isEqualTo(3);
        assertThat(content(page)).extracting(p -> p.get("id")).containsExactly(ids.get(2), ids.get(1));
        assertThat(content(body(getJson("/api/cards/" + card.id() + "/payments?page=1&size=2", card.owner()))))
                .extracting(p -> p.get("id")).containsExactly(ids.get(0));
        assertThat(status(getJson("/api/cards/" + card.id() + "/payments?page=-1", card.owner()))).isEqualTo(400);
    }

    // AC-016-07: GET of an unknown payment of an own card
    @Test
    void getPayment_unknownId_is404CardPaymentNotFound() throws Exception {
        CardRef card = newCard();

        for (String id : new String[]{UUID.randomUUID().toString(), "not-a-uuid"}) {
            MvcResult result = getJson("/api/cards/" + card.id() + "/payments/" + id, card.owner());
            assertThat(status(result)).as(id).isEqualTo(404);
            assertThat(errorCode(result)).isEqualTo("CARD_PAYMENT_NOT_FOUND");
        }
    }
}
