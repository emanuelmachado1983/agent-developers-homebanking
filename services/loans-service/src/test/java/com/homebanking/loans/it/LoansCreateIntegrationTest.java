package com.homebanking.loans.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** POST /api/loans: AC-014-01, AC-014-02, AC-014-11 (parallel POSTs) and AC-014-12 (one active loan). */
class LoansCreateIntegrationTest extends LoansIntegrationTestSupport {

    // AC-014-01
    @Test
    void validPost_returns202WithLocation_savesPendingWithFrozenRateAndFullSchedule_andSendsExactlyOneCredit()
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        String corr = UUID.randomUUID().toString();

        MvcResult result = postLoan(owner, corr, loanBody(account, "\"100000.00\"", "12"));

        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        Map<String, Object> accepted = body(result);
        assertThat(accepted).containsOnlyKeys("id", "status");
        assertThat(accepted.get("status")).isEqualTo("PENDING");
        UUID id = UUID.fromString((String) accepted.get("id"));
        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/api/loans/" + id);
        LoanRef loan = new LoanRef(id, owner, account, corr, 12);

        assertThat(status(id)).isEqualTo("PENDING");
        assertThat(stepAttempts(id)).isEqualTo(1);
        assertThat(nextTimeoutAt(id)).isNotNull();
        Map<String, Object> view = detail(loan);
        assertThat(view.get("annualRate")).isEqualTo("65.00");
        assertThat(view.get("installmentAmount")).isEqualTo("11549.22");
        assertThat(view.get("totalInterest")).isEqualTo("38590.62");
        assertThat(view.get("totalAmount")).isEqualTo("138590.62");
        assertThat(installmentsOf(view)).hasSize(12).allSatisfy(i -> {
            assertThat(i.get("status")).isEqualTo("SCHEDULED");
            assertThat(i.get("dueAt")).isNull();
            assertThat(i.get("attempts")).isEqualTo(0);
        });

        List<ConsumerRecord<String, String>> sent = settledRecords(commands, loan, CREDIT);
        assertThat(sent).hasSize(1);
        ConsumerRecord<String, String> command = sent.getFirst();
        assertThat(command.key()).isEqualTo(account);
        Map<String, Object> payload = json(command.value());
        assertThat(payload).containsOnlyKeys("operationId", "sagaId", "accountNumber", "amount", "currency",
                "entryType", "description");
        assertThat(payload.get("operationId")).isEqualTo(disbursementOp(id).toString());
        assertThat(payload.get("sagaId")).isEqualTo(id.toString());
        assertThat(payload.get("accountNumber")).isEqualTo(account);
        assertThat(payload.get("amount")).isEqualTo("100000.00");
        assertThat(payload.get("currency")).isEqualTo("ARS");
        assertThat(payload.get("entryType")).isEqualTo("LOAN_DISBURSEMENT");
        assertThat(payload.get("description")).isEqualTo("Loan disbursement");
        Map<String, String> headers = KafkaTestConsumer.headers(command);
        assertThat(headers.get("messageType")).isEqualTo("CreditAccount.v1");
        assertThat(headers.get("messageId")).isNotBlank();
        assertThat(headers.get("occurredAt")).isNotBlank();
        assertThat(headers.get("correlationId")).isEqualTo(corr);
        assertThat(headers.get("causationId")).isNotBlank();
        assertThat(headers.get("replyTo")).isEqualTo(REPLIES);
        assertThat(settledRecords(commands, loan, DEBIT)).isEmpty();
    }

    // AC-014-01: "10000" and "10000.5" style amounts are accepted and stored with scale 2
    @ParameterizedTest
    @ValueSource(strings = {"\"10000\"", "\"10000.5\"", "\"10000.50\""})
    void amountsWithFewerThanTwoDecimals_areAccepted(String amount) throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");

        MvcResult result = postLoan(owner, null, loanBody(account, amount, "6"));

        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        LoanRef loan = new LoanRef(UUID.fromString((String) body(result).get("id")), owner, account, "x", 6);
        assertThat((String) detail(loan).get("amount")).matches("10000\\.(00|50)");
    }

    // AC-014-02: 400s on the body, nothing saved or published
    @ParameterizedTest
    @ValueSource(strings = {"\"10000.001\"", "100000.00", "100000", "\"0\"", "\"0.00\"", "\"-1.00\"", "\"-10000.00\"",
            "\"abc\"", "\"\"", "\"1e5\"", "\"10 000\"", "null"})
    void invalidAmount_returns400AndPublishesNothing(String amount) throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        int loans = count("loan");
        int outbox = outboxRows();

        MvcResult result = postLoan(owner, null, loanBody(account, amount, "12"));

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(body(result).get("errorCode")).isEqualTo("VALIDATION_ERROR");
        assertThat(count("loan")).isEqualTo(loans);
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-014-02
    @Test
    void missingAmountMissingTermOrWrongTypes_return400() throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        int loans = count("loan");
        int outbox = outboxRows();

        List<String> bodies = List.of(
                loanBody(account, null, "12"),
                loanBody(account, "\"10000.00\"", null),
                loanBody(account, "\"10000.00\"", "\"12\""),
                loanBody(account, "\"10000.00\"", "12.5"),
                loanBody(account, "\"10000.00\"", "null"),
                loanBody(account, "\"10000.00\"", "true"),
                "{\"amount\":\"10000.00\",\"termMonths\":12}",
                "{\"accountNumber\":null,\"amount\":\"10000.00\",\"termMonths\":12}",
                "{\"accountNumber\":123,\"amount\":\"10000.00\",\"termMonths\":12}",
                "not json", "");
        for (String bodyText : bodies) {
            MvcResult result = postLoan(owner, null, bodyText);

            assertThat(result.getResponse().getStatus()).as(bodyText).isEqualTo(400);
            assertThat(body(result).get("errorCode")).as(bodyText).isEqualTo("VALIDATION_ERROR");
        }
        assertThat(count("loan")).isEqualTo(loans);
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-014-02: 404, identical for another user's account and a missing one
    @Test
    void accountOfAnotherUserOrMissing_returnsTheSame404AndPublishesNothing() throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        int loans = count("loan");
        int outbox = outboxRows();

        MvcResult notMine = postLoan(UUID.randomUUID(), null, loanBody(account, "\"10000.00\"", "12"));
        MvcResult missing = postLoan(UUID.randomUUID(), null, loanBody("9999999999", "\"10000.00\"", "12"));

        assertThat(notMine.getResponse().getStatus()).isEqualTo(404);
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(notMine).get("errorCode")).isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(body(notMine)).isEqualTo(body(missing));
        assertThat(notMine.getResponse().getContentAsString()).doesNotContain(owner.toString());
        assertThat(count("loan")).isEqualTo(loans);
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-014-02
    @Test
    void usdAccount_returns422CurrencyNotSupported_andPublishesNothing() throws Exception {
        UUID owner = UUID.randomUUID();
        String usd = openAccount(owner, "USD");
        int loans = count("loan");
        int outbox = outboxRows();

        MvcResult result = postLoan(owner, null, loanBody(usd, "\"10000.00\"", "12"));

        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(result).get("errorCode")).isEqualTo("CURRENCY_NOT_SUPPORTED");
        assertThat(count("loan")).isEqualTo(loans);
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-014-02
    @ParameterizedTest
    @ValueSource(ints = {1, 7, 48})
    void termNotOffered_returns422_andPublishesNothing(int term) throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        int loans = count("loan");
        int outbox = outboxRows();

        MvcResult result = postLoan(owner, null, loanBody(account, "\"10000.00\"", String.valueOf(term)));

        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(result).get("errorCode")).isEqualTo("TERM_NOT_OFFERED");
        assertThat(count("loan")).isEqualTo(loans);
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-014-02: the spec only says "an integer" for rule 1 and "not offered" for rule 4, so a zero or negative term
    // may be 400 or 422 (see "Spec questions"); in both cases nothing is saved or published.
    @ParameterizedTest
    @ValueSource(ints = {0, -6})
    void zeroOrNegativeTerm_isRejected_andPublishesNothing(int term) throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        int loans = count("loan");
        int outbox = outboxRows();

        MvcResult result = postLoan(owner, null, loanBody(account, "\"10000.00\"", String.valueOf(term)));

        assertThat(result.getResponse().getStatus()).isIn(400, 422);
        assertThat(count("loan")).isEqualTo(loans);
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-014-02: the limits
    @Test
    void amountUnderTheMinimumOrOverTheMaximum_returns422_andPublishesNothing() throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        int loans = count("loan");
        int outbox = outboxRows();

        MvcResult below = postLoan(owner, null, loanBody(account, "\"9999.99\"", "12"));
        MvcResult above = postLoan(owner, null, loanBody(account, "\"1000000.01\"", "12"));
        MvcResult tiny = postLoan(owner, null, loanBody(account, "\"0.01\"", "12"));
        MvcResult huge = postLoan(owner, null, loanBody(account, "\"99999999.00\"", "12"));

        assertThat(below.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(below).get("errorCode")).isEqualTo("AMOUNT_BELOW_MINIMUM");
        assertThat(tiny.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(tiny).get("errorCode")).isEqualTo("AMOUNT_BELOW_MINIMUM");
        assertThat(above.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(above).get("errorCode")).isEqualTo("AMOUNT_ABOVE_MAXIMUM");
        assertThat(huge.getResponse().getStatus()).isEqualTo(422);
        assertThat(body(huge).get("errorCode")).isEqualTo("AMOUNT_ABOVE_MAXIMUM");
        assertThat(count("loan")).isEqualTo(loans);
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-014-02: exactly the minimum and the maximum are accepted
    @Test
    void exactlyTheMinimumAndTheMaximum_areAccepted() throws Exception {
        for (String amount : new String[]{"10000.00", "1000000.00"}) {
            UUID owner = UUID.randomUUID();
            String account = openAccount(owner, "ARS");

            MvcResult result = postLoan(owner, null, loanBody(account, "\"" + amount + "\"", "36"));

            assertThat(result.getResponse().getStatus()).as(amount).isEqualTo(202);
            LoanRef loan = new LoanRef(UUID.fromString((String) body(result).get("id")), owner, account, "c", 36);
            Map<String, Object> view = detail(loan);
            assertThat(view.get("amount")).isEqualTo(amount);
            assertThat(view.get("annualRate")).isEqualTo("75.00");
            assertThat(installmentsOf(view)).hasSize(36);
        }
    }

    // AC-014-02: validation order 1..6
    @Test
    void validationOrder_bodyThenAccountThenCurrencyThenTermThenLimitsThenActiveLoan() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        UUID owner = UUID.randomUUID();
        String ars = openAccount(owner, "ARS");
        String usd = openAccount(owner, "USD");
        UUID stranger = UUID.randomUUID();

        // 1 beats 2: invalid body on an account that is not mine -> 400
        assertThat(postLoan(stranger, null, loanBody(ars, "\"abc\"", "12")).getResponse().getStatus()).isEqualTo(400);
        // 2 beats 3, 4, 5: not my account (term and amount also wrong) -> 404
        assertThat(postLoan(stranger, null, loanBody(usd, "\"5.00\"", "7")).getResponse().getStatus()).isEqualTo(404);
        // 3 beats 4 and 5: USD account with bad term and amount -> CURRENCY_NOT_SUPPORTED
        assertThat(body(postLoan(owner, null, loanBody(usd, "\"5.00\"", "7"))).get("errorCode"))
                .isEqualTo("CURRENCY_NOT_SUPPORTED");
        // 4 beats 5: bad term and bad amount -> TERM_NOT_OFFERED
        assertThat(body(postLoan(owner, null, loanBody(ars, "\"5.00\"", "7"))).get("errorCode"))
                .isEqualTo("TERM_NOT_OFFERED");
        // 6 comes last: with an active loan, a bad term / amount is still 422 and a good request is 409
        newLoan(commands, owner, ars, "\"10000.00\"", 6);
        assertThat(body(postLoan(owner, null, loanBody(ars, "\"5.00\"", "12"))).get("errorCode"))
                .isEqualTo("AMOUNT_BELOW_MINIMUM");
        assertThat(body(postLoan(owner, null, loanBody(ars, "\"10000.00\"", "7"))).get("errorCode"))
                .isEqualTo("TERM_NOT_OFFERED");
        MvcResult conflict = postLoan(owner, null, loanBody(ars, "\"10000.00\"", "12"));
        assertThat(conflict.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(conflict).get("errorCode")).isEqualTo("ACTIVE_LOAN_EXISTS");
    }

    // AC-014-11
    @Test
    void parallelPostsOfTheSameUser_exactlyOne202AndTheRest409_andOneCommand() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        for (int round = 0; round < 3; round++) {
            UUID owner = UUID.randomUUID();
            String account = openAccount(owner, "ARS");
            int threads = 6;
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch go = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            List<Future<MvcResult>> futures = new ArrayList<>();
            try {
                for (int i = 0; i < threads; i++) {
                    futures.add(pool.submit(() -> {
                        ready.countDown();
                        go.await();
                        return postLoan(owner, UUID.randomUUID().toString(), loanBody(account, "\"20000.00\"", "12"));
                    }));
                }
                ready.await();
                go.countDown();
                List<Integer> statuses = new ArrayList<>();
                UUID created = null;
                for (Future<MvcResult> f : futures) {
                    MvcResult r = f.get();
                    statuses.add(r.getResponse().getStatus());
                    if (r.getResponse().getStatus() == 409) {
                        assertThat(body(r).get("errorCode")).isEqualTo("ACTIVE_LOAN_EXISTS");
                    } else if (r.getResponse().getStatus() == 202) {
                        created = UUID.fromString((String) body(r).get("id"));
                    }
                }

                assertThat(statuses.stream().filter(s -> s == 202).count()).as(statuses.toString()).isEqualTo(1);
                assertThat(statuses.stream().filter(s -> s == 409).count()).as(statuses.toString())
                        .isEqualTo(threads - 1);
                assertThat(jdbc.queryForObject("select count(*) from loan where owner_id = ?", Integer.class, owner))
                        .isEqualTo(1);
                LoanRef loan = new LoanRef(created, owner, account, "c", 12);
                assertThat(settledRecords(commands, loan, CREDIT)).hasSize(1);
            } finally {
                pool.shutdownNow();
            }
        }
    }

    // AC-014-12
    @Test
    void secondPost_whilePending_isRejectedWith409AndPublishesNothing() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef loan = newLoan(commands);
        int loans = count("loan");
        int outbox = outboxRows();

        MvcResult second = postLoan(loan.owner(), null, loanBody(loan.account(), "\"20000.00\"", "6"));

        assertThat(second.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(second).get("errorCode")).isEqualTo("ACTIVE_LOAN_EXISTS");
        assertThat(count("loan")).isEqualTo(loans);
        assertThat(outboxRows()).isEqualTo(outbox);
    }

    // AC-014-12
    @Test
    void secondPost_whileActive_isRejectedWith409() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef loan = activeLoan(commands);

        MvcResult second = postLoan(loan.owner(), null, loanBody(loan.account(), "\"20000.00\"", "6"));

        assertThat(second.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(second).get("errorCode")).isEqualTo("ACTIVE_LOAN_EXISTS");
    }

    // AC-014-12
    @Test
    void secondPost_whileRequiresAttention_isRejectedWith409() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef loan = activeLoan(commands, "\"10000.00\"", 6);
        runCollectionAt(dueAt(loan, 1));
        awaitDebit(commands, loan, 1, 1);
        replyAndAwait(loan, installmentOp(loan.id(), 1, 1), "AccountDebitRejected", "ACCOUNT_NOT_FOUND");
        assertThat(status(loan.id())).isEqualTo("REQUIRES_ATTENTION");

        MvcResult second = postLoan(loan.owner(), null, loanBody(loan.account(), "\"20000.00\"", "6"));

        assertThat(second.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(second).get("errorCode")).isEqualTo("ACTIVE_LOAN_EXISTS");
    }

    // AC-014-12
    @Test
    void afterFailed_aNewLoanIsAllowed() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef loan = newLoan(commands);
        replyAndAwait(loan, disbursementOp(loan.id()), "AccountCreditRejected", "ACCOUNT_NOT_FOUND");
        assertThat(status(loan.id())).isEqualTo("FAILED");

        MvcResult again = postLoan(loan.owner(), null, loanBody(loan.account(), "\"20000.00\"", "6"));

        assertThat(again.getResponse().getStatus()).isEqualTo(202);
        assertThat(body(again).get("id")).isNotEqualTo(loan.id().toString());
        assertThat(jdbc.queryForObject("select count(*) from loan where owner_id = ?", Integer.class, loan.owner()))
                .isEqualTo(2);
    }

    // AC-014-12
    @Test
    void afterPaidOff_aNewLoanIsAllowed() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef loan = activeLoan(commands, "\"10000.00\"", 6);
        payOff(commands, loan);

        MvcResult again = postLoan(loan.owner(), null, loanBody(loan.account(), "\"20000.00\"", "6"));

        assertThat(again.getResponse().getStatus()).isEqualTo(202);
    }

    // AC-014-12: another user is never blocked
    @Test
    void anotherUserCanTakeALoanWhileOneIsActive() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        newLoan(commands);

        LoanRef other = newLoan(commands);

        assertThat(status(other.id())).isEqualTo("PENDING");
    }
}
