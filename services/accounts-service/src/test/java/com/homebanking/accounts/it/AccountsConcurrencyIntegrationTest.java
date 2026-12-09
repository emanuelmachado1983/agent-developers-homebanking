package com.homebanking.accounts.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Concurrency over REST and Kafka (pessimistic lock, no lost update, money conserved). Not transactional: every
 * operation commits on its own. The ledger invariant is checked after each test by the base class (AC-003-14).
 */
class AccountsConcurrencyIntegrationTest extends AccountsIntegrationTestSupport {

    // AC-003-12
    @Test
    void rest_100ParallelWithdrawalsOf20_onBalance1000_exactly50Succeed_finalZero_50Entries() throws Exception {
        Fixture f = fundedAccount("1000.00");

        List<Integer> statuses = ConcurrencySupport.runInParallel(100, i ->
                postJson("/api/accounts/" + f.number() + "/withdrawals", f.user(), "{\"amount\":\"20.00\"}")
                        .getResponse().getStatus());

        assertThat(statuses).filteredOn(s -> s == 201).hasSize(50);
        assertThat(statuses).filteredOn(s -> s == 422).hasSize(50);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("0.00");
        assertThat(jdbc.queryForObject("select count(*) from ledger_entry where account_number = ? and entry_type = "
                + "'WITHDRAWAL'", Integer.class, f.number())).isEqualTo(50);
        List<BigDecimal> balancesAfter = jdbc.queryForList("select balance_after from ledger_entry where "
                + "account_number = ? and entry_type = 'WITHDRAWAL' order by seq", BigDecimal.class, f.number());
        assertThat(balancesAfter).as("no lost update: 980, 960, ... 0 in order")
                .extracting(BigDecimal::intValueExact)
                .containsExactlyElementsOf(java.util.stream.IntStream.iterate(980, v -> v - 20).limit(50).boxed().toList());

        awaitOutboxDrained();
        KafkaTestConsumer events = consumer(EVENTS);
        events.drainToEnd();
        assertThat(events.records().stream().filter(r -> f.number().equals(r.key()))
                .filter(r -> "LedgerEntryRecorded.v1".equals(KafkaTestConsumer.headers(r).get("messageType")))
                .map(r -> json(r.value()).get("entryType")).filter("WITHDRAWAL"::equals))
                .as("one LedgerEntryRecorded per successful withdrawal").hasSize(50);
    }

    // Concurrency: parallel deposits conserve money
    @Test
    void rest_100ParallelDeposits_noLostUpdate_moneyConserved() throws Exception {
        Fixture f = fundedAccount("0");

        List<Integer> statuses = ConcurrencySupport.runInParallel(100, i ->
                postJson("/api/accounts/" + f.number() + "/deposits", f.user(), "{\"amount\":\"10.01\"}")
                        .getResponse().getStatus());

        assertThat(statuses).containsOnly(201);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("1001.00");
        assertThat(entryCount(f.number())).isEqualTo(100);
    }

    // Concurrency: deposits and withdrawals mixed, and a withdrawal that would only be possible with a lost update
    @Test
    void rest_parallelDepositsAndWithdrawals_balanceMatchesTheAcceptedOperations() throws Exception {
        Fixture f = fundedAccount("100.00");

        List<String> results = ConcurrencySupport.runInParallel(60, i -> {
            boolean deposit = i % 2 == 0;
            int status = postJson("/api/accounts/" + f.number() + (deposit ? "/deposits" : "/withdrawals"), f.user(),
                    "{\"amount\":\"" + (deposit ? "7.00" : "11.00") + "\"}").getResponse().getStatus();
            return (deposit ? "D" : "W") + status;
        });

        long deposits = results.stream().filter("D201"::equals).count();
        long withdrawals = results.stream().filter("W201"::equals).count();
        assertThat(deposits).isEqualTo(30);
        assertThat(results).allMatch(r -> r.equals("D201") || r.equals("W201") || r.equals("W422"));
        BigDecimal expected = new BigDecimal("100.00").add(new BigDecimal("7.00").multiply(BigDecimal.valueOf(deposits)))
                .subtract(new BigDecimal("11.00").multiply(BigDecimal.valueOf(withdrawals)));
        assertThat(balanceOf(f.number())).isEqualByComparingTo(expected);
        assertThat(entryCount(f.number())).isEqualTo(1 + (int) deposits + (int) withdrawals);
    }

    // AC-003-13
    // Sequential by design: all commands share one key (the account number), hence one partition and one consumer
    // thread, so they are processed in order. This test proves the outcome (50 debited / 50 rejected); the real
    // contention test is the mixed REST + Kafka test below.
    @Test
    void kafka_100DebitCommandsOf20WithDifferentOperationIds_onBalance1000_50Debited_50Rejected_finalZero()
            throws Exception {
        Fixture f = fundedAccount("1000.00");
        KafkaTestConsumer replies = consumer(REPLIES);
        KafkaTestConsumer dlt = consumer(COMMANDS_DLT);
        List<UUID> sagas = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            UUID saga = UUID.randomUUID();
            sagas.add(saga);
            sendDebit(f.number(), UUID.randomUUID(), saga, f.number(), f.user(), "20.00", "ARS");
        }

        List<ConsumerRecord<String, String>> all = awaitRecords(replies, keys(sagas), 100);

        assertThat(all).hasSize(100);
        Map<String, Long> byType = all.stream()
                .collect(Collectors.groupingBy(r -> KafkaTestConsumer.headers(r).get("messageType"),
                        Collectors.counting()));
        assertThat(byType).containsEntry("AccountDebited.v1", 50L).containsEntry("AccountDebitRejected.v1", 50L);
        assertThat(all.stream().filter(r -> "AccountDebitRejected.v1".equals(KafkaTestConsumer.headers(r).get("messageType")))
                .map(r -> json(r.value()).get("reason"))).containsOnly("INSUFFICIENT_FUNDS");
        assertThat(balanceOf(f.number())).isEqualByComparingTo("0.00");
        assertThat(jdbc.queryForObject("select count(*) from ledger_entry where account_number = ? and entry_type = "
                + "'TRANSFER_OUT'", Integer.class, f.number())).isEqualTo(50);
        assertThat(dlt.drainToEnd()).as("rejections never reach the DLT").noneMatch(r -> f.number().equals(r.key()));
    }

    // AC-003-13 + AC-003-12 combined: REST withdrawals and Kafka debits race for the same money
    @Test
    void restWithdrawalsAndKafkaDebitsInParallel_onBalance1000_exactly50OperationsSucceed_finalZero() throws Exception {
        Fixture f = fundedAccount("1000.00");
        KafkaTestConsumer replies = consumer(REPLIES);
        List<UUID> sagas = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            sagas.add(UUID.randomUUID());
        }

        List<Integer> restStatuses = new ArrayList<>(ConcurrencySupport.runInParallel(100, i -> {
            if (i < 50) {
                return postJson("/api/accounts/" + f.number() + "/withdrawals", f.user(), "{\"amount\":\"20.00\"}")
                        .getResponse().getStatus();
            }
            sendDebit(f.number(), UUID.randomUUID(), sagas.get(i - 50), f.number(), f.user(), "20.00", "ARS");
            return -1;
        }));

        List<ConsumerRecord<String, String>> all = awaitRecords(replies, keys(sagas), 50);
        long restOk = restStatuses.stream().filter(s -> s == 201).count();
        long kafkaOk = all.stream()
                .filter(r -> "AccountDebited.v1".equals(KafkaTestConsumer.headers(r).get("messageType"))).count();
        assertThat(restStatuses).filteredOn(s -> s >= 0).allMatch(s -> s == 201 || s == 422);
        assertThat(restOk + kafkaOk).as("exactly 50 of the 100 operations succeed").isEqualTo(50);
        assertThat(balanceOf(f.number())).isEqualByComparingTo("0.00");
        assertThat(jdbc.queryForObject("select count(*) from ledger_entry where account_number = ? and entry_type in "
                + "('WITHDRAWAL','TRANSFER_OUT')", Integer.class, f.number())).isEqualTo(50);
    }

    // Duplicate command arriving while the same money is also being moved by others: still applied once
    @Test
    void kafka_duplicatesOfTheSameOperationAmongManyCommands_areAppliedOnce() throws Exception {
        Fixture f = fundedAccount("1000.00");
        KafkaTestConsumer replies = consumer(REPLIES);
        UUID sharedOperation = UUID.randomUUID();
        UUID sharedSaga = UUID.randomUUID();
        List<UUID> sagas = new ArrayList<>(List.of(sharedSaga));
        for (int i = 0; i < 10; i++) {
            sendDebit(f.number(), sharedOperation, sharedSaga, f.number(), f.user(), "100.00", "ARS");
            UUID other = UUID.randomUUID();
            sagas.add(other);
            sendDebit(f.number(), UUID.randomUUID(), other, f.number(), f.user(), "10.00", "ARS");
        }

        awaitRecords(replies, keys(sagas), 20);
        awaitProcessedUpTo(replies, f.number());

        // the shared operation once (100.00) + 10 distinct operations (10.00 each)
        assertThat(balanceOf(f.number())).isEqualByComparingTo("800.00");
        Set<Object> sharedBalances = replies.withKey(sharedSaga.toString()).stream()
                .map(r -> json(r.value()).get("balanceAfter")).collect(Collectors.toSet());
        assertThat(sharedBalances).as("10 identical replies").hasSize(1);
    }
}
