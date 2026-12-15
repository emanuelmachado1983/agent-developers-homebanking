package com.homebanking.accounts.it;

import com.homebanking.testing.kafka.DeadLetterAssertions;
import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC-014 AC-014-15: the loan disbursement credit and the installment debit of loans-service. */
class LoanCommandsIntegrationTest extends AccountsIntegrationTestSupport {

    static final String LOAN_REPLIES = "loans.replies";

    private void debit(String entryType, String replyTo, UUID operation, UUID saga, String account, UUID requestedBy,
                       String amount, String description) {
        String json = debitJson(operation, saga, account, requestedBy, amount, "ARS")
                .replaceFirst("\"entryType\":\"[A-Z_]+\"", "\"entryType\":\"" + entryType + "\"")
                .replace("\"description\":\"test debit\"", "\"description\":\"" + description + "\"");
        sendCommand(UUID.randomUUID().toString(), "DebitAccount.v1", account, json, replyTo, "corr-" + saga);
    }

    private void credit(String entryType, String replyTo, UUID operation, UUID saga, String account, String amount,
                        String currency) {
        String json = creditJson(operation, saga, account, amount, currency, entryType);
        sendCommand(UUID.randomUUID().toString(), "CreditAccount.v1", account, json, replyTo, "corr-" + saga);
    }

    // AC-014-15
    @Test
    void loanDisbursement_fromLoansReplies_creditsRecordsEntryWithLoanIdAndRepliesThere() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(LOAN_REPLIES);
        KafkaTestConsumer transferReplies = consumer(REPLIES);
        KafkaTestConsumer events = consumer(EVENTS);
        UUID operation = UUID.randomUUID();
        UUID loan = UUID.randomUUID();

        credit("LOAN_DISBURSEMENT", LOAN_REPLIES, operation, loan, f.number(), "10000.00", "ARS");

        ConsumerRecord<String, String> reply = awaitRecords(replies, loan.toString(), 1).getFirst();
        Map<String, Object> payload = json(reply.value());
        assertThat(payload.get("operationId")).isEqualTo(operation.toString());
        assertThat(payload.get("sagaId")).isEqualTo(loan.toString());
        assertThat(payload.get("balanceAfter")).isEqualTo("10100.00");
        assertThat(KafkaTestConsumer.headers(reply).get("messageType")).isEqualTo("AccountCredited.v1");
        assertThat(balanceOf(f.number())).isEqualByComparingTo("10100.00");
        Map<String, Object> entry = jdbc.queryForMap("select reference from ledger_entry "
                + "where account_number = ? and entry_type = 'LOAN_DISBURSEMENT'", f.number());
        assertThat(entry.get("REFERENCE")).isEqualTo(loan.toString());
        Map<String, Object> ledger = awaitRecords(events, f.number(), 3).stream()
                .filter(r -> "LedgerEntryRecorded.v1".equals(KafkaTestConsumer.headers(r).get("messageType")))
                .map(r -> json(r.value()))
                .filter(p -> "LOAN_DISBURSEMENT".equals(p.get("entryType"))).findFirst().orElseThrow();
        assertThat(ledger.get("reference")).isEqualTo(loan.toString());
        assertThat(transferReplies.drainToEnd()).noneMatch(r -> loan.toString().equals(r.key()));
    }

    // AC-014-15
    @Test
    void loanInstallment_fromLoansReplies_debitsRecordsEntryAndRepliesThere() throws Exception {
        Fixture f = fundedAccount("5000.00");
        KafkaTestConsumer replies = consumer(LOAN_REPLIES);
        KafkaTestConsumer events = consumer(EVENTS);
        UUID operation = UUID.randomUUID();
        UUID loan = UUID.randomUUID();

        debit("LOAN_INSTALLMENT", LOAN_REPLIES, operation, loan, f.number(), f.user(), "1970.17",
                "Loan installment 1/6");

        ConsumerRecord<String, String> reply = awaitRecords(replies, loan.toString(), 1).getFirst();
        assertThat(KafkaTestConsumer.headers(reply).get("messageType")).isEqualTo("AccountDebited.v1");
        assertThat(json(reply.value()).get("balanceAfter")).isEqualTo("3029.83");
        assertThat(balanceOf(f.number())).isEqualByComparingTo("3029.83");
        Map<String, Object> entry = jdbc.queryForMap("select description, reference from ledger_entry "
                + "where account_number = ? and entry_type = 'LOAN_INSTALLMENT'", f.number());
        assertThat(entry.get("REFERENCE")).isEqualTo(loan.toString());
        assertThat(entry.get("DESCRIPTION")).isEqualTo("Loan installment 1/6");
        Map<String, Object> ledger = awaitRecords(events, f.number(), 3).stream()
                .filter(r -> "LedgerEntryRecorded.v1".equals(KafkaTestConsumer.headers(r).get("messageType")))
                .map(r -> json(r.value()))
                .filter(p -> "LOAN_INSTALLMENT".equals(p.get("entryType"))).findFirst().orElseThrow();
        assertThat(ledger.get("amount")).isEqualTo("1970.17");
    }

    // AC-014-15: same operationId twice -> applied once, the reply repeated
    @Test
    void loanCommands_sameOperationIdTwice_areAppliedOnce() throws Exception {
        Fixture f = fundedAccount("1000.00");
        KafkaTestConsumer replies = consumer(LOAN_REPLIES);
        UUID credit = UUID.randomUUID();
        UUID debit = UUID.randomUUID();
        UUID loan = UUID.randomUUID();

        credit("LOAN_DISBURSEMENT", LOAN_REPLIES, credit, loan, f.number(), "500.00", "ARS");
        credit("LOAN_DISBURSEMENT", LOAN_REPLIES, credit, loan, f.number(), "500.00", "ARS");
        debit("LOAN_INSTALLMENT", LOAN_REPLIES, debit, loan, f.number(), f.user(), "100.00", "Loan installment 1/6");
        debit("LOAN_INSTALLMENT", LOAN_REPLIES, debit, loan, f.number(), f.user(), "100.00", "Loan installment 1/6");

        assertThat(awaitRecords(replies, loan.toString(), 4)).hasSize(4);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("1400.00");
    }

    // AC-014-15: business rejections are replies on loans.replies, never DLT
    @Test
    void loanInstallment_rejections_replyRejectedOnTheLoansTopic() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(LOAN_REPLIES);
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        UUID insufficient = UUID.randomUUID();
        UUID wrongOwner = UUID.randomUUID();
        UUID missing = UUID.randomUUID();

        debit("LOAN_INSTALLMENT", LOAN_REPLIES, UUID.randomUUID(), insufficient, f.number(), f.user(), "100.01", "x");
        debit("LOAN_INSTALLMENT", LOAN_REPLIES, UUID.randomUUID(), wrongOwner, f.number(), UUID.randomUUID(),
                "10.00", "x");
        debit("LOAN_INSTALLMENT", LOAN_REPLIES, UUID.randomUUID(), missing, "9999999999", f.user(), "10.00", "x");

        for (Map.Entry<UUID, String> expected : Map.of(insufficient, "INSUFFICIENT_FUNDS",
                wrongOwner, "NOT_ACCOUNT_OWNER", missing, "ACCOUNT_NOT_FOUND").entrySet()) {
            ConsumerRecord<String, String> reply = awaitRecords(replies, expected.getKey().toString(), 1).getFirst();
            assertThat(KafkaTestConsumer.headers(reply).get("messageType")).isEqualTo("AccountDebitRejected.v1");
            assertThat(json(reply.value()).get("reason")).isEqualTo(expected.getValue());
        }
        assertThat(balanceOf(f.number())).isEqualByComparingTo("100.00");
        assertThat(dlt.drainToEnd()).noneMatch(r -> f.number().equals(r.key()));
    }

    // AC-014-15: a credit rejected (currency mismatch) is a reply
    @Test
    void loanDisbursement_toAnAccountInAnotherCurrency_repliesRejected() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(LOAN_REPLIES);
        UUID loan = UUID.randomUUID();

        credit("LOAN_DISBURSEMENT", LOAN_REPLIES, UUID.randomUUID(), loan, f.number(), "10.00", "USD");

        ConsumerRecord<String, String> reply = awaitRecords(replies, loan.toString(), 1).getFirst();
        assertThat(KafkaTestConsumer.headers(reply).get("messageType")).isEqualTo("AccountCreditRejected.v1");
        assertThat(json(reply.value()).get("reason")).isEqualTo("CURRENCY_MISMATCH");
        assertThat(balanceOf(f.number())).isEqualByComparingTo("100.00");
    }

    // AC-014-15: wrong direction goes straight to the DLT
    @Test
    void wrongDirectionLoanTypes_goStraightToTheDlt_noReply_noChange() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(LOAN_REPLIES);
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        UUID creditSaga = UUID.randomUUID();
        credit("LOAN_INSTALLMENT", LOAN_REPLIES, UUID.randomUUID(), creditSaga, f.number(), "10.00", "ARS");
        ConsumerRecord<String, String> dead = dlt.awaitRecord(f.number(), TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, COMMANDS, f.number(), dead);

        UUID debitSaga = UUID.randomUUID();
        debit("LOAN_DISBURSEMENT", LOAN_REPLIES, UUID.randomUUID(), debitSaga, f.number(), f.user(), "10.00", "x");
        awaitRecordsInDlt(dlt, 2);

        assertThat(replies.withKey(creditSaga.toString())).isEmpty();
        assertThat(replies.withKey(debitSaga.toString())).isEmpty();
        assertThat(balanceOf(f.number())).isEqualByComparingTo("100.00");
    }

    private void awaitRecordsInDlt(KafkaTestConsumer dlt, int count) {
        org.awaitility.Awaitility.await().atMost(TIMEOUT).until(() -> {
            dlt.poll();
            return dlt.records().size() >= count;
        });
    }

    // AC-014-15: the allowlist is exact: other topics, including the DLT of loans, are invalid
    @ParameterizedTest(name = "replyTo={0}")
    @ValueSource(strings = {"loans.replies-dlt", "loans.events", "loans.replies.other", "LOANS.REPLIES"})
    void loanCommands_withReplyToOutsideTheAllowlist_goStraightToTheDlt_noChange(String replyTo) throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        awaitOutboxDrained();
        UUID saga = UUID.randomUUID();

        debit("LOAN_INSTALLMENT", replyTo, UUID.randomUUID(), saga, f.number(), f.user(), "10.00", "x");

        ConsumerRecord<String, String> dead = dlt.awaitRecord(f.number(), TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, COMMANDS, f.number(), dead);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("100.00");
    }

    // AC-014-15: the old replyTo topics and entry types keep working
    @Test
    void existingTransferTypes_stillWork_withTheirOwnReplyTopic() throws Exception {
        Fixture f = fundedAccount("100.00");
        KafkaTestConsumer replies = consumer(REPLIES);
        UUID saga = UUID.randomUUID();

        debit("TRANSFER_OUT", REPLIES, UUID.randomUUID(), saga, f.number(), f.user(), "10.00", "x");

        assertThat(awaitRecords(replies, saga.toString(), 1)).hasSize(1);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("90.00");
    }
}
