package com.homebanking.movements.it;

import com.homebanking.testing.kafka.DeadLetterAssertions;
import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** SPEC-014 AC-014-16: the loan ledger entries in the statement. */
class LoanMovementsIntegrationTest extends MovementsIntegrationTestSupport {

    private static Instant t(int hours) {
        return BASE.plus(Duration.ofHours(hours));
    }

    // AC-014-16
    @Test
    void loanEntries_appearWithRightDirectionLoanIdAndOtherLinksNull() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        UUID loanId = UUID.randomUUID();
        UUID disbursement = UUID.randomUUID();
        UUID installment = UUID.randomUUID();
        UUID plain = UUID.randomUUID();
        awaitProcessed(
                openAccount(number, owner, "CAJA_AHORRO", "ARS"),
                ledger(plain, number, owner, "DEPOSIT", "100.00", "ARS", "100.00", null, null, t(0)),
                ledger(disbursement, number, owner, "LOAN_DISBURSEMENT", "10000.00", "ARS", "10100.00",
                        "Loan disbursement", loanId.toString(), t(1)),
                ledger(installment, number, owner, "LOAN_INSTALLMENT", "1970.17", "ARS", "8129.83",
                        "Loan installment 1/6", loanId.toString(), t(2)));

        List<Map<String, Object>> content = content(list(owner, null));

        Map<String, Object> credit = byEntry(content, disbursement);
        assertThat(credit.get("entryType")).isEqualTo("LOAN_DISBURSEMENT");
        assertThat(credit.get("direction")).isEqualTo("CREDIT");
        assertThat(credit.get("loanId")).isEqualTo(loanId.toString());
        assertThat(credit.get("description")).isEqualTo("Loan disbursement");
        Map<String, Object> debit = byEntry(content, installment);
        assertThat(debit.get("entryType")).isEqualTo("LOAN_INSTALLMENT");
        assertThat(debit.get("direction")).isEqualTo("DEBIT");
        assertThat(debit.get("loanId")).isEqualTo(loanId.toString());
        assertThat(debit.get("amount")).isEqualTo("1970.17");
        for (Map<String, Object> m : List.of(credit, debit)) {
            assertThat(m).containsKeys("transfer", "fixedDepositId", "paymentId");
            assertThat(m.get("transfer")).isNull();
            assertThat(m.get("fixedDepositId")).isNull();
            assertThat(m.get("paymentId")).isNull();
        }
        // every other movement has the field, null
        Map<String, Object> deposit = byEntry(content, plain);
        assertThat(deposit).containsKey("loanId");
        assertThat(deposit.get("loanId")).isNull();
    }

    // AC-014-16: the filter accepts the new types
    @Test
    void entryTypeFilter_acceptsTheLoanTypes() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        UUID dep = UUID.randomUUID();
        UUID disb = UUID.randomUUID();
        UUID inst = UUID.randomUUID();
        awaitProcessed(
                ledger(dep, number, owner, "DEPOSIT", "500.00", "ARS", "500.00", null, null, t(0)),
                ledger(disb, number, owner, "LOAN_DISBURSEMENT", "10000.00", "ARS", "10500.00", "Loan disbursement",
                        UUID.randomUUID().toString(), t(1)),
                ledger(inst, number, owner, "LOAN_INSTALLMENT", "100.00", "ARS", "10400.00", "Loan installment 1/6",
                        UUID.randomUUID().toString(), t(2)));

        assertThat(content(list(owner, "entryType=LOAN_DISBURSEMENT"))).extracting(m -> m.get("entryId"))
                .containsExactly(disb.toString());
        assertThat(content(list(owner, "entryType=LOAN_INSTALLMENT"))).extracting(m -> m.get("entryId"))
                .containsExactly(inst.toString());
    }

    // AC-014-16: another user never sees it
    @Test
    void loanEntry_isNeverVisibleToAnotherUser() throws Exception {
        UUID owner = UUID.randomUUID();
        String number = newAccountNumber();
        awaitProcessed(ledger(UUID.randomUUID(), number, owner, "LOAN_DISBURSEMENT", "10.00", "ARS", "10.00", "x",
                UUID.randomUUID().toString(), t(0)));

        assertThat(content(list(UUID.randomUUID(), null))).isEmpty();
    }

    // AC-014-16: a LOAN_* entry with a null or non-UUID reference is an invalid message (-> DLT)
    @Test
    void loanEntryWithNullOrNonUuidReference_goesToAccountsDltAndStoresNothing() throws Exception {
        UUID owner = UUID.randomUUID();
        KafkaTestConsumer dlt = consumer(ACCOUNTS_DLT);
        for (String type : new String[]{"LOAN_DISBURSEMENT", "LOAN_INSTALLMENT"}) {
            for (String reference : new String[]{null, "not-a-uuid", ""}) {
                String number = newAccountNumber();
                UUID entry = UUID.randomUUID();
                String json = ledgerJson(entry, number, owner, type, "10.00", "ARS", "0.00", null, reference, t(0));
                String messageId = msgId();
                PRODUCED_MESSAGE_IDS.add(messageId);
                KafkaTestProducer.send(broker, ACCOUNTS_EVENTS, number, json,
                        KafkaTestProducer.envelope(messageId, "LedgerEntryRecorded.v1", "corr-loan-dlt"));

                ConsumerRecord<String, String> dead = dlt.awaitRecord(number, TIMEOUT);

                DeadLetterAssertions.assertReachedDltWithoutRetries(broker, ACCOUNTS_EVENTS, number, dead);
                assertThat(jdbc.queryForObject("select count(*) from movement where entry_id = ?", Integer.class,
                        entry)).isZero();
            }
        }
        assertThat(content(list(owner, null))).isEmpty();
    }
}
