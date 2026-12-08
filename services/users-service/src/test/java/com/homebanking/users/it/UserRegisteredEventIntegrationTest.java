package com.homebanking.users.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** SPEC-001: UserRegistered.v1 on users.events (docs/EVENTS.md), through the outbox. */
class UserRegisteredEventIntegrationTest extends UsersIntegrationTestSupport {

    // AC-001-05
    @Test
    void register_publishesExactlyOneUserRegisteredWithPayloadKeyAndEnvelopeHeaders() throws Exception {
        String correlationId = UUID.randomUUID().toString();
        String email = uniqueEmail();
        String dni = uniqueDni();
        try (KafkaTestConsumer consumer = KafkaTestConsumer.forTopics(broker, USERS_EVENTS)) {
            Instant before = Instant.now();
            MvcResult result = mockMvc.perform(post("/api/auth/register")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("X-Correlation-Id", correlationId)
                    .content(body(email, "  Ana Perez  ", dni, VALID_PASSWORD))).andReturn();
            assertThat(result.getResponse().getStatus()).isEqualTo(201);
            Map<String, Object> response = json(result);
            String userId = (String) response.get("id");

            List<ConsumerRecord<String, String>> all = drainUsingSentinel(consumer);
            List<ConsumerRecord<String, String>> mine = all.stream().filter(r -> userId.equals(r.key())).toList();
            assertThat(mine).hasSize(1);
            ConsumerRecord<String, String> record = mine.getFirst();

            // key = userId
            assertThat(record.key()).isEqualTo(userId);

            // payload: exactly { userId, email, fullName, registeredAt }
            Map<String, Object> payload = json(record.value());
            assertThat(payload).containsOnlyKeys("userId", "email", "fullName", "registeredAt");
            assertThat(payload).containsEntry("userId", userId)
                    .containsEntry("email", email)
                    .containsEntry("fullName", "Ana Perez");
            assertThat(Instant.parse((String) payload.get("registeredAt")))
                    .isEqualTo(Instant.parse((String) response.get("registeredAt")));
            assertThat(record.value()).doesNotContain(dni, VALID_PASSWORD, "$2a$", "$2b$", "$2y$");

            // envelope headers
            Map<String, String> headers = KafkaTestConsumer.headers(record);
            assertThat(headers).containsKeys("messageId", "messageType", "correlationId", "causationId", "occurredAt");
            assertThat(headers).doesNotContainKey("replyTo");    // events have no replyTo
            assertThatCode(() -> UUID.fromString(headers.get("messageId"))).doesNotThrowAnyException();
            assertThat(headers.get("messageType")).isEqualTo("UserRegistered.v1");
            assertThat(headers.get("correlationId")).isEqualTo(correlationId);
            assertThat(headers.get("causationId")).isNotBlank().isNotEqualTo(headers.get("messageId"));
            assertThat(Instant.parse(headers.get("occurredAt")))
                    .isBetween(before.minusSeconds(5), Instant.now().plusSeconds(5));
            assertThat(headers.values()).noneMatch(v -> v != null && (v.contains(dni) || v.contains(VALID_PASSWORD)));
        }
    }

    // AC-001-05: without X-Correlation-Id the message still carries a correlationId
    @Test
    void register_withoutCorrelationHeader_stillSendsAllEnvelopeHeaders() throws Exception {
        try (KafkaTestConsumer consumer = KafkaTestConsumer.forTopics(broker, USERS_EVENTS)) {
            String userId = (String) registerOk(uniqueEmail()).get("id");

            await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                    assertThat(consumer.poll()).anyMatch(r -> userId.equals(r.key())));
            ConsumerRecord<String, String> record =
                    consumer.records().stream().filter(r -> userId.equals(r.key())).findFirst().orElseThrow();
            Map<String, String> headers = KafkaTestConsumer.headers(record);
            for (String header : List.of("messageId", "messageType", "correlationId", "causationId", "occurredAt")) {
                assertThat(headers.get(header)).as(header).isNotBlank();
            }
        }
    }

    // AC-001-05 / AC-001-03: the event carries the normalised (lowercase) email
    @Test
    void register_withMixedCaseEmail_publishesLowercaseEmail() throws Exception {
        String mixed = "Event.Case-" + UUID.randomUUID() + "@Example.COM";
        try (KafkaTestConsumer consumer = KafkaTestConsumer.forTopics(broker, USERS_EVENTS)) {
            String userId = (String) registerOk(mixed).get("id");

            await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                    assertThat(consumer.poll()).anyMatch(r -> userId.equals(r.key())));
            String value = consumer.records().stream().filter(r -> userId.equals(r.key())).findFirst()
                    .orElseThrow().value();
            assertThat(json(value)).containsEntry("email", mixed.toLowerCase(Locale.ROOT));
        }
    }

    // AC-001-06
    @Test
    void failedRegistrations_400And409_publishNothingAndWriteNoOutboxRow() throws Exception {
        String existingEmail = uniqueEmail();
        String existingDni = uniqueDni();
        try (KafkaTestConsumer consumer = KafkaTestConsumer.forTopics(broker, USERS_EVENTS)) {
            registerOk(existingEmail, "Ana Perez", existingDni, VALID_PASSWORD);
            Integer outboxBefore = jdbc.queryForObject("select count(*) from outbox_message", Integer.class);

            String invalidEmail = uniqueEmail();
            String dniConflictEmail = uniqueEmail();
            assertProblem(register(body(invalidEmail, "Ana Perez", "12", VALID_PASSWORD)), 400, "VALIDATION_ERROR");
            assertProblem(register(body(invalidEmail, "Ana Perez", uniqueDni(), "short")), 400, "VALIDATION_ERROR");
            assertProblem(register(body(existingEmail.toUpperCase(Locale.ROOT), "Dup Email", uniqueDni(),
                    VALID_PASSWORD)), 409, "EMAIL_ALREADY_EXISTS");
            assertProblem(register(body(dniConflictEmail, "Dup Dni", existingDni, VALID_PASSWORD)),
                    409, "DNI_ALREADY_EXISTS");
            assertProblem(register("{bad json"), 400, "VALIDATION_ERROR");

            assertThat(jdbc.queryForObject("select count(*) from outbox_message", Integer.class))
                    .isEqualTo(outboxBefore);

            List<ConsumerRecord<String, String>> all = drainUsingSentinel(consumer);
            assertThat(all).noneMatch(r -> r.value().contains(invalidEmail) || r.value().contains(dniConflictEmail)
                    || r.value().contains("Dup Email") || r.value().contains("Dup Dni"));
            assertThat(all).filteredOn(r -> r.value().toLowerCase(Locale.ROOT).contains(existingEmail)).hasSize(1);
        }
    }
}
