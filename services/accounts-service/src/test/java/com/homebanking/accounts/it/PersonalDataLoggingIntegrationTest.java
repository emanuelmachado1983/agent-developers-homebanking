package com.homebanking.accounts.it;

import com.homebanking.testing.kafka.DeadLetterAssertions;
import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.testing.kafka.KafkaTestProducer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * D-003-03: no email, DNI or full name in the logs (docs/CONVENTIONS.md, Logging), also when the flow fails, is
 * delivered twice or the payload is invalid.
 */
@ExtendWith(OutputCaptureExtension.class)
class PersonalDataLoggingIntegrationTest extends AccountsIntegrationTestSupport {

    private static final String DNI = "30123456";

    private static String event(UUID user, String email, String fullName, String extra) {
        return "{\"userId\":\"" + user + "\",\"email\":\"" + email + "\",\"fullName\":\"" + fullName + "\""
                + extra + ",\"registeredAt\":\"2026-12-08T10:00:00Z\"}";
    }

    private static void assertNoPersonalData(CapturedOutput output, String... values) {
        for (String value : values) {
            assertThat(output.getAll()).as("log must not contain '%s'", value).doesNotContain(value);
        }
    }

    // D-003-03
    @Test
    void userRegisteredFlow_neverLogsEmailDniOrFullName_evenWhenDeliveredTwice(CapturedOutput output) throws Exception {
        UUID user = UUID.randomUUID();
        String email = "zelda.fitzgerald." + user.toString().substring(0, 8) + "@example.org";
        String fullName = "Zelda Quuxington Fitzgerald";
        String json = event(user, email, fullName, "");
        String messageId = UUID.randomUUID().toString();
        UUID barrier = UUID.randomUUID();

        KafkaTestProducer.send(broker, USERS, user.toString(), json,
                KafkaTestProducer.envelope(messageId, "UserRegistered.v1", "corr-pii"));
        KafkaTestProducer.send(broker, USERS, user.toString(), json,
                KafkaTestProducer.envelope(messageId, "UserRegistered.v1", "corr-pii"));
        KafkaTestProducer.send(broker, USERS, user.toString(), json,
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), "UserRegistered.v1", "corr-pii"));
        sendBarrier(barrier);
        await().atMost(TIMEOUT).until(() ->
                !getJson("/api/accounts", barrier).getResponse().getContentAsString().equals("[]"));
        await().atMost(TIMEOUT).until(() ->
                !getJson("/api/accounts", user).getResponse().getContentAsString().equals("[]"));

        assertNoPersonalData(output, email, fullName, "Zelda", "Fitzgerald", "Quuxington", DNI);
    }

    // D-003-03: an invalid UserRegistered (poison, goes to the DLT) is not logged with its payload
    @Test
    void invalidUserRegistered_goesToDlt_withoutLoggingPersonalData(CapturedOutput output) throws Exception {
        UUID user = UUID.randomUUID();
        String email = "poison.person." + user.toString().substring(0, 8) + "@example.org";
        String fullName = "Poison Pellegrini Person";
        String key = user.toString();
        // required field registeredAt is missing -> invalid message
        String json = "{\"userId\":\"" + user + "\",\"email\":\"" + email + "\",\"fullName\":\"" + fullName
                + "\",\"dni\":\"" + DNI + "\"}";
        KafkaTestConsumer dlt = consumer("users.events-dlt");

        KafkaTestProducer.send(broker, USERS, key, json,
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), "UserRegistered.v1", "corr-pii-2"));

        ConsumerRecord<String, String> dead = dlt.awaitRecord(key, TIMEOUT);
        DeadLetterAssertions.assertReachedDltWithoutRetries(broker, USERS, key, dead);
        assertNoPersonalData(output, email, fullName, "Pellegrini", DNI);
    }

    // D-003-03: constraint violations (parallel duplicate account) must not leak SQL values into the logs
    @Test
    void duplicateAccountRace_doesNotLogOwnerValuesFromConstraintErrors(CapturedOutput output) throws Exception {
        UUID user = UUID.randomUUID();
        ConcurrencySupport.runInParallel(8, i ->
                postJson("/api/accounts", user, "{\"type\":\"CUENTA_CORRIENTE\",\"currency\":\"ARS\"}")
                        .getResponse().getStatus());

        assertThat(output.getAll()).as("owner id bound in an INSERT / unique violation").doesNotContain(user.toString());
        assertThat(output.getAll()).doesNotContain("Unique index or primary key violation");
    }

    private void sendBarrier(UUID user) {
        KafkaTestProducer.send(broker, USERS, user.toString(),
                event(user, "barrier-" + user + "@example.net", "Barrier Person", ""),
                KafkaTestProducer.envelope(UUID.randomUUID().toString(), "UserRegistered.v1", "corr-barrier"));
    }
}
