package com.homebanking.loans.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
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

import static org.assertj.core.api.Assertions.assertThat;

/** GET endpoints: AC-014-13 (ownership, detail, list), AC-014-14 (offer, quote), AC-014-18 (401 on the service). */
class LoansQueryIntegrationTest extends LoansIntegrationTestSupport {

    // AC-014-13
    @Test
    void detail_ofAnotherUsersLoan_isTheSame404AsAMissingOne_andNeverLeaksData() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef loan = newLoan(commands);

        MvcResult stranger = getJson("/api/loans/" + loan.id(), UUID.randomUUID());
        MvcResult missing = getJson("/api/loans/" + UUID.randomUUID(), UUID.randomUUID());
        MvcResult malformed = getJson("/api/loans/not-a-uuid", loan.owner());

        assertThat(stranger.getResponse().getStatus()).isEqualTo(404);
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(malformed.getResponse().getStatus()).isEqualTo(404);
        assertThat(body(stranger).get("errorCode")).isEqualTo("LOAN_NOT_FOUND");
        Map<String, Object> strangerBody = new java.util.HashMap<>(body(stranger));
        Map<String, Object> missingBody = new java.util.HashMap<>(body(missing));
        strangerBody.remove("instance");
        missingBody.remove("instance");
        assertThat(strangerBody).isEqualTo(missingBody);
        assertThat(stranger.getResponse().getContentAsString()).doesNotContain(loan.owner().toString())
                .doesNotContain(loan.account());
    }

    // AC-014-13: the body has the specified fields and none of the internal ones
    @Test
    @SuppressWarnings("unchecked")
    void detail_hasTheSpecifiedFields_andNoInternalOnes() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef loan = newLoan(commands, "\"100000.00\"", 12);

        Map<String, Object> view = detail(loan);

        assertThat(view).containsKeys("id", "accountNumber", "currency", "amount", "termMonths", "annualRate",
                "installmentAmount", "totalInterest", "totalAmount", "status", "failureReason", "createdAt",
                "disbursedAt", "paidOffAt", "updatedAt", "paidInstallments", "outstandingPrincipal",
                "nextInstallment", "installments");
        assertThat(view).doesNotContainKeys("ownerId", "correlationId", "stepAttempts", "nextTimeoutAt",
                "attentionReason", "activeOwnerId", "nextCollectionAt", "requestedBy");
        assertThat(view.get("id")).isEqualTo(loan.id().toString());
        assertThat(view.get("accountNumber")).isEqualTo(loan.account());
        assertThat(view.get("currency")).isEqualTo("ARS");
        assertThat(view.get("amount")).isEqualTo("100000.00");
        assertThat(view.get("termMonths")).isEqualTo(12);
        assertThat(view.get("status")).isEqualTo("PENDING");
        assertThat(view.get("failureReason")).isNull();
        assertThat(view.get("disbursedAt")).isNull();
        assertThat(view.get("paidOffAt")).isNull();
        assertThat(view.get("paidInstallments")).isEqualTo(0);
        assertThat(view.get("outstandingPrincipal")).isEqualTo("100000.00");
        Map<String, Object> next = (Map<String, Object>) view.get("nextInstallment");
        assertThat(next.get("number")).isEqualTo(1);
        assertThat(next).containsKeys("number", "amount", "principal", "interest", "balanceAfter", "dueAt", "status",
                "overdue", "attempts", "lastFailureReason", "paidAt");
        Map<String, Object> first = installment(view, 1);
        assertThat(first.get("amount")).isEqualTo("11549.22");
        assertThat(first.get("principal")).isEqualTo("6132.55");
        assertThat(first.get("interest")).isEqualTo("5416.67");
        assertThat(first.get("balanceAfter")).isEqualTo("93867.45");
        assertThat(first.get("overdue")).isEqualTo(false);
        Map<String, Object> last = installment(view, 12);
        assertThat(last.get("amount")).isEqualTo("11549.20");
        assertThat(last.get("interest")).isEqualTo("593.44");
        assertThat(last.get("principal")).isEqualTo("10955.76");
        assertThat(last.get("balanceAfter")).isEqualTo("0.00");
    }

    // AC-014-13: paidInstallments, outstandingPrincipal, nextInstallment and overdue follow the saga
    @Test
    @SuppressWarnings("unchecked")
    void detail_derivedFields_followPaidInstallmentsAndOverdue() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef loan = activeLoan(commands, "\"100000.00\"", 12);
        payInstallment(commands, loan, 1);

        Map<String, Object> afterOne = detail(loan);

        assertThat(afterOne.get("paidInstallments")).isEqualTo(1);
        assertThat(afterOne.get("outstandingPrincipal")).isEqualTo("93867.45");
        Map<String, Object> next = (Map<String, Object>) afterOne.get("nextInstallment");
        assertThat(next.get("number")).isEqualTo(2);
        assertThat(installment(afterOne, 1).get("status")).isEqualTo("PAID");
        assertThat(installment(afterOne, 1).get("paidAt")).isNotNull();
        assertThat(installment(afterOne, 1).get("overdue")).isEqualTo(false);

        // installment 2 fails for funds: OVERDUE; installment 3 is past due too but still SCHEDULED
        runCollectionAt(dueAt(loan, 2));
        awaitDebit(commands, loan, 2, 1);
        replyAndAwait(loan, installmentOp(loan.id(), 2, 1), "AccountDebitRejected", "INSUFFICIENT_FUNDS");
        clock.set(dueAt(loan, 3).plusSeconds(1));

        Map<String, Object> late = detail(loan);

        assertThat(installment(late, 2).get("status")).isEqualTo("OVERDUE");
        assertThat(installment(late, 2).get("overdue")).isEqualTo(true);
        assertThat(installment(late, 2).get("lastFailureReason")).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(installment(late, 2).get("attempts")).isEqualTo(1);
        assertThat(installment(late, 3).get("status")).as("domain status, not yet attempted").isEqualTo("SCHEDULED");
        assertThat(installment(late, 3).get("overdue")).as("past its due date and unpaid").isEqualTo(true);
        assertThat(installment(late, 4).get("overdue")).isEqualTo(false);
        assertThat(late.get("paidInstallments")).isEqualTo(1);
        assertThat(late.get("outstandingPrincipal")).isEqualTo("93867.45");
        Map<String, Object> nextLate = (Map<String, Object>) late.get("nextInstallment");
        assertThat(nextLate.get("number")).isEqualTo(2);
        assertThat(late.get("status")).isEqualTo("ACTIVE");
    }

    // AC-014-13
    @Test
    void detail_ofAFailedLoan_showsTheReason_andOfAPaidOffLoan_noNextInstallment() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        LoanRef failed = newLoan(commands);
        replyAndAwait(failed, disbursementOp(failed.id()), "AccountCreditRejected", "CURRENCY_MISMATCH");
        Map<String, Object> failedView = detail(failed);
        assertThat(failedView.get("status")).isEqualTo("FAILED");
        assertThat(failedView.get("failureReason")).isEqualTo("CURRENCY_MISMATCH");
        assertThat(failedView.get("disbursedAt")).isNull();
        assertThat(failedView.get("paidInstallments")).isEqualTo(0);
        assertThat(failedView.get("outstandingPrincipal")).isEqualTo("100000.00");

        LoanRef paid = activeLoan(commands, "\"10000.00\"", 6);
        payOff(commands, paid);
        Map<String, Object> paidView = detail(paid);
        assertThat(paidView.get("status")).isEqualTo("PAID_OFF");
        assertThat(paidView.get("paidOffAt")).isNotNull();
        assertThat(paidView.get("paidInstallments")).isEqualTo(6);
        assertThat(paidView.get("outstandingPrincipal")).isEqualTo("0.00");
        assertThat(paidView).containsKey("nextInstallment");
        assertThat(paidView.get("nextInstallment")).isNull();
        assertThat(installmentsOf(paidView)).allSatisfy(i -> {
            assertThat(i.get("status")).isEqualTo("PAID");
            assertThat(i.get("overdue")).isEqualTo(false);
        });
    }

    // AC-014-13: list: only mine, newest first, no installments, page shape, size cap
    @Test
    @SuppressWarnings("unchecked")
    void list_showsOnlyTheCallersLoans_newestFirst_withoutInstallments_andPaged() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        List<LoanRef> created = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            clock.advance(Duration.ofSeconds(1));
            LoanRef loan = newLoan(commands, owner, account, "\"" + (10000 + i) + ".00\"", 6);
            replyAndAwait(loan, disbursementOp(loan.id()), "AccountCreditRejected", "ACCOUNT_NOT_FOUND");
            created.add(loan);
        }
        LoanRef someoneElse = newLoan(commands);

        MvcResult result = getJson("/api/loans", owner);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> page = body(result);
        assertThat(page).containsKeys("content", "page", "size", "totalElements", "totalPages");
        assertThat(page.get("page")).isEqualTo(0);
        assertThat(page.get("size")).isEqualTo(20);
        assertThat(page.get("totalElements")).isEqualTo(3);
        assertThat(page.get("totalPages")).isEqualTo(1);
        List<Map<String, Object>> content = (List<Map<String, Object>>) page.get("content");
        assertThat(content).extracting(m -> m.get("id")).containsExactly(created.get(2).id().toString(),
                created.get(1).id().toString(), created.get(0).id().toString());
        assertThat(content).allSatisfy(m -> {
            assertThat(m).doesNotContainKey("installments");
            assertThat(m).containsKeys("nextInstallment", "paidInstallments", "outstandingPrincipal", "status",
                    "amount", "termMonths", "annualRate");
            assertThat(m).doesNotContainKeys("ownerId", "correlationId", "stepAttempts");
        });
        assertThat(result.getResponse().getContentAsString()).doesNotContain(someoneElse.id().toString());

        Map<String, Object> second = body(getJson("/api/loans?page=1&size=2", owner));
        assertThat(second.get("totalPages")).isEqualTo(2);
        assertThat(second.get("totalElements")).isEqualTo(3);
        List<Map<String, Object>> secondContent = (List<Map<String, Object>>) second.get("content");
        assertThat(secondContent).extracting(m -> m.get("id")).containsExactly(created.get(0).id().toString());

        assertThat(body(getJson("/api/loans?size=1000", owner)).get("size")).isEqualTo(100);
        assertThat(getJson("/api/loans?page=-1", owner).getResponse().getStatus()).isEqualTo(400);
        assertThat(getJson("/api/loans?size=0", owner).getResponse().getStatus()).isEqualTo(400);
        MvcResult empty = getJson("/api/loans", UUID.randomUUID());
        assertThat(empty.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(empty).get("totalElements")).isEqualTo(0);
    }

    // AC-014-14
    @Test
    void offer_returnsTheConfiguredTable() throws Exception {
        MvcResult result = getJson("/api/loans/offer", UUID.randomUUID());

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> offer = body(result);
        assertThat(offer.get("currency")).isEqualTo("ARS");
        assertThat(offer.get("terms")).isEqualTo(List.of(6, 12, 18, 24, 36));
        assertThat(offer.get("minimumAmount")).isEqualTo("10000.00");
        assertThat(offer.get("maximumAmount")).isEqualTo("1000000.00");
        assertThat(offer.get("rates")).isEqualTo(List.of(
                Map.of("termMonths", 6, "annualRate", "60.00"),
                Map.of("termMonths", 12, "annualRate", "65.00"),
                Map.of("termMonths", 18, "annualRate", "68.00"),
                Map.of("termMonths", 24, "annualRate", "70.00"),
                Map.of("termMonths", 36, "annualRate", "75.00")));
    }

    // AC-014-14: the quote of the first example, and it stores and sends nothing
    @Test
    @SuppressWarnings("unchecked")
    void quote_returnsTheScheduleOfTheSpecExample_andStoresAndSendsNothing() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        awaitOutboxDrained();
        int sentBefore = commands.drainToEnd().size();
        int loans = count("loan");
        int installments = count("loan_installment");
        int outbox = outboxRows();

        MvcResult result = getJson("/api/loans/quote?amount=100000.00&termMonths=12", UUID.randomUUID());

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> quote = body(result);
        assertThat(quote.get("currency")).isEqualTo("ARS");
        assertThat(quote.get("amount")).isEqualTo("100000.00");
        assertThat(quote.get("termMonths")).isEqualTo(12);
        assertThat(quote.get("annualRate")).isEqualTo("65.00");
        assertThat(quote.get("installmentAmount")).isEqualTo("11549.22");
        assertThat(quote.get("totalInterest")).isEqualTo("38590.62");
        assertThat(quote.get("totalAmount")).isEqualTo("138590.62");
        List<Map<String, Object>> rows = (List<Map<String, Object>>) quote.get("installments");
        assertThat(rows).hasSize(12);
        assertThat(rows.getFirst()).containsEntry("number", 1).containsEntry("amount", "11549.22")
                .containsEntry("principal", "6132.55").containsEntry("interest", "5416.67")
                .containsEntry("balanceAfter", "93867.45");
        assertThat(rows.getLast()).containsEntry("number", 12).containsEntry("amount", "11549.20")
                .containsEntry("interest", "593.44").containsEntry("principal", "10955.76")
                .containsEntry("balanceAfter", "0.00");
        assertThat(count("loan")).isEqualTo(loans);
        assertThat(count("loan_installment")).isEqualTo(installments);
        assertThat(outboxRows()).isEqualTo(outbox);
        awaitOutboxDrained();
        assertThat(commands.drainToEnd()).hasSize(sentBefore);
    }

    // AC-014-14: the second example, and a quote equals what the POST then stores
    @Test
    @SuppressWarnings("unchecked")
    void quote_ofTheSecondExample_isExact_andMatchesTheLoanThatIsThenCreated() throws Exception {
        UUID owner = UUID.randomUUID();
        String account = openAccount(owner, "ARS");
        Map<String, Object> quote = body(getJson("/api/loans/quote?amount=10000&termMonths=6", owner));
        assertThat(quote.get("amount")).isEqualTo("10000.00");
        assertThat(quote.get("annualRate")).isEqualTo("60.00");
        assertThat(quote.get("installmentAmount")).isEqualTo("1970.17");
        assertThat(quote.get("totalInterest")).isEqualTo("1821.05");
        assertThat(quote.get("totalAmount")).isEqualTo("11821.05");

        MvcResult created = postLoan(owner, null, loanBody(account, "\"10000.00\"", "6"));
        LoanRef loan = new LoanRef(UUID.fromString((String) body(created).get("id")), owner, account, "c", 6);
        Map<String, Object> view = detail(loan);

        assertThat(view.get("installmentAmount")).isEqualTo(quote.get("installmentAmount"));
        assertThat(view.get("totalInterest")).isEqualTo(quote.get("totalInterest"));
        assertThat(view.get("totalAmount")).isEqualTo(quote.get("totalAmount"));
        List<Map<String, Object>> quoted = (List<Map<String, Object>>) quote.get("installments");
        for (int i = 0; i < 6; i++) {
            Map<String, Object> stored = installment(view, i + 1);
            assertThat(stored.get("amount")).isEqualTo(quoted.get(i).get("amount"));
            assertThat(stored.get("principal")).isEqualTo(quoted.get(i).get("principal"));
            assertThat(stored.get("interest")).isEqualTo(quoted.get(i).get("interest"));
            assertThat(stored.get("balanceAfter")).isEqualTo(quoted.get(i).get("balanceAfter"));
        }
        assertThat(installment(view, 6).get("amount")).isEqualTo("1970.20");
    }

    // AC-014-14: the quote of every offered term has a schedule of that many rows
    @ParameterizedTest
    @ValueSource(ints = {6, 12, 18, 24, 36})
    void quote_hasOneRowPerMonth(int term) throws Exception {
        Map<String, Object> quote = body(getJson("/api/loans/quote?amount=250000.00&termMonths=" + term,
                UUID.randomUUID()));

        assertThat(quote.get("installments")).asList().hasSize(term);
    }

    // AC-014-14
    @ParameterizedTest
    @ValueSource(strings = {"", "amount=100000.00", "termMonths=12", "amount=abc&termMonths=12",
            "amount=100000.001&termMonths=12", "amount=0&termMonths=12", "amount=-5.00&termMonths=12",
            "amount=100000.00&termMonths=abc", "amount=100000.00&termMonths=", "amount=&termMonths=12",
            "amount=100000.00&termMonths=12.5"})
    void quote_withMissingOrInvalidParams_returns400(String query) throws Exception {
        MvcResult result = getJson("/api/loans/quote?" + query, UUID.randomUUID());

        assertThat(result.getResponse().getStatus()).as(query).isEqualTo(400);
        assertThat(body(result).get("errorCode")).isEqualTo("VALIDATION_ERROR");
    }

    // AC-014-14
    @Test
    void quote_businessErrors_are422WithTheirCodes() throws Exception {
        assertQuote("amount=100000.00&termMonths=7", "TERM_NOT_OFFERED");
        assertQuote("amount=9999.99&termMonths=12", "AMOUNT_BELOW_MINIMUM");
        assertQuote("amount=1000000.01&termMonths=12", "AMOUNT_ABOVE_MAXIMUM");
        assertThat(getJson("/api/loans/quote?amount=10000.00&termMonths=12", UUID.randomUUID()).getResponse()
                .getStatus()).isEqualTo(200);
        assertThat(getJson("/api/loans/quote?amount=1000000.00&termMonths=12", UUID.randomUUID()).getResponse()
                .getStatus()).isEqualTo(200);
    }

    private void assertQuote(String query, String code) throws Exception {
        MvcResult result = getJson("/api/loans/quote?" + query, UUID.randomUUID());
        assertThat(result.getResponse().getStatus()).as(query).isEqualTo(422);
        assertThat(body(result).get("errorCode")).isEqualTo(code);
    }

    // AC-014-18 (service side): the service itself answers 401 without X-User-Id
    @Test
    void everyEndpointWithoutXUserId_returns401() throws Exception {
        List<MvcResult> results = List.of(
                getJson("/api/loans/offer", null),
                getJson("/api/loans/quote?amount=10000.00&termMonths=6", null),
                getJson("/api/loans", null),
                getJson("/api/loans/" + UUID.randomUUID(), null),
                postLoan(null, null, loanBody("0000000001", "\"10000.00\"", "6")));
        for (MvcResult r : results) {
            assertThat(r.getResponse().getStatus()).isEqualTo(401);
            assertThat(body(r).get("errorCode")).isEqualTo("UNAUTHORIZED");
        }
    }

    // AC-014-01: createdAt comes from the service clock
    @Test
    void createdAt_isTheClockOfTheService() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        clock.advance(Duration.ofSeconds(5));
        Instant now = clock.instant();

        LoanRef loan = newLoan(commands);

        assertThat(Instant.parse((String) detail(loan).get("createdAt"))).isEqualTo(now);
    }
}
