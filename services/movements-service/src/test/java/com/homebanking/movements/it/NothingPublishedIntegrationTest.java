package com.homebanking.movements.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** AC-006-16: a pure read model publishes nothing, whatever it consumes. */
class NothingPublishedIntegrationTest extends MovementsIntegrationTestSupport {

    // AC-006-16
    @Test
    void afterConsumingEverything_outboxIsEmptyAndNoMessageWasPublishedByTheService() throws Exception {
        UUID owner = UUID.randomUUID();
        String a = newAccountNumber(), b = newAccountNumber();
        UUID transferId = UUID.randomUUID();
        awaitProcessed(
                openAccount(a, owner, "CAJA_AHORRO", "ARS"),
                deposit(a, owner, "100.00", "100.00", BASE),
                ledger(UUID.randomUUID(), a, owner, "TRANSFER_OUT", "10.00", "ARS", "90.00", null,
                        transferId.toString(), BASE.plusSeconds(1)),
                completed(transferId, a, b, "10.00", "ARS"),
                failed(transferId, a, b, "10.00", "ARS", true));   // contradiction: still publishes nothing
        list(owner, null);
        totals(owner, null);

        assertThat(count("outbox_message")).isZero();
        try (KafkaTestConsumer commands = KafkaTestConsumer.forTopics(broker, "accounts.commands");
             KafkaTestConsumer replies = KafkaTestConsumer.forTopics(broker, "transfers.replies");
             KafkaTestConsumer events = KafkaTestConsumer.forTopics(broker, ACCOUNTS_EVENTS, TRANSFERS_EVENTS)) {
            assertThat(commands.drainToEnd()).isEmpty();
            assertThat(replies.drainToEnd()).isEmpty();
            // every record on the event topics was produced by a test (simulated service), none by movements-service
            assertThat(events.drainToEnd()).isNotEmpty().allSatisfy(r ->
                    assertThat(PRODUCED_MESSAGE_IDS).contains(KafkaTestConsumer.headers(r).get("messageId")));
        }
        // no topic was created for the service's own use
        try (AdminClient admin = AdminClient.create(
                Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString()))) {
            Set<String> topics = admin.listTopics().names().get();
            assertThat(topics).allSatisfy(t -> assertThat(t).matches("(accounts|transfers|__).*"));
            assertThat(topics).noneMatch(t -> t.startsWith("movements"));
        }
    }
}
