package com.homebanking.movements.it;

import com.homebanking.movements.MovementsServiceApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.beans.factory.annotation.Autowired;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * AC-006-17 (D-006-04). Run 1 is the test's own context. It is stopped (its consumers leave the group, offsets stay
 * committed in Kafka); run 2 is a brand new application context with an empty database in the same consumer group.
 */
@DirtiesContext
class RebuildOnRestartIntegrationTest extends MovementsIntegrationTestSupport {

    @Autowired
    KafkaListenerEndpointRegistry registry;

    // AC-006-17
    @Test
    void restartWithEmptyDbAndCommittedOffsets_rebuildsTheSameStatement_noMissingNoDuplicates() throws Exception {
        UUID u1 = UUID.randomUUID(), u2 = UUID.randomUUID();
        String a1 = newAccountNumber(), a2 = newAccountNumber();
        UUID transferId = UUID.randomUUID();
        List<String> run1 = new ArrayList<>(List.of(
                openAccount(a1, u1, "CAJA_AHORRO", "ARS"),
                openAccount(a2, u2, "CAJA_AHORRO", "ARS"),
                deposit(a1, u1, "1000.00", "1000.00", BASE),
                deposit(a2, u2, "10.00", "10.00", BASE.plusSeconds(1)),
                ledger(UUID.randomUUID(), a1, u1, "TRANSFER_OUT", "150.00", "ARS", "850.00", "Alquiler",
                        transferId.toString(), BASE.plusSeconds(2)),
                ledger(UUID.randomUUID(), a2, u2, "TRANSFER_IN", "150.00", "ARS", "160.00", "Alquiler",
                        transferId.toString(), BASE.plusSeconds(2)),
                completed(transferId, a1, a2, "150.00", "ARS")));
        awaitProcessed(run1.toArray(String[]::new));
        Map<String, Object> before1 = list(u1, "size=100");
        Map<String, Object> before2 = list(u2, "size=100");
        List<Map<String, Object>> totalsBefore = totals(u1, null);
        assertThat(content(before1)).hasSize(2);

        // the service goes down: offsets stay committed
        registry.stop();

        // events published while the service is down are also part of the statement after the restart
        UUID lateEntry = UUID.randomUUID();
        String late = ledger(lateEntry, a1, u1, "WITHDRAWAL", "50.00", "ARS", "800.00", null, null,
                BASE.plusSeconds(10));

        try (ConfigurableApplicationContext run2 = new SpringApplicationBuilder(MovementsServiceApplication.class)
                .web(WebApplicationType.SERVLET)
                .profiles("test")
                .properties("server.port=0",
                        "spring.datasource.url=jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1",
                        "spring.kafka.bootstrap-servers=" + broker.getBrokersAsString())
                .run()) {
            JdbcTemplate jdbc2 = run2.getBean(JdbcTemplate.class);
            assertThat(jdbc2.queryForObject("select count(*) from movement", Integer.class)).isNotNull();
            String port = run2.getEnvironment().getProperty("local.server.port");
            List<String> expectedIds = new ArrayList<>(run1);
            expectedIds.add(late);
            for (String messageId : expectedIds) {
                await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(200)).until(() ->
                        jdbc2.queryForObject("select count(*) from processed_message where message_id = ?",
                                Integer.class, messageId) == 1);
            }

            Map<String, Object> after1 = get(port, u1, "size=100");
            Map<String, Object> after2 = get(port, u2, "size=100");
            // everything of run 1 is back, identical (same entries, same join with the outcome)
            List<Map<String, Object>> after1WithoutLate = content(after1).stream()
                    .filter(m -> !lateEntry.toString().equals(m.get("entryId"))).toList();
            assertThat(after1WithoutLate).isEqualTo(content(before1));
            assertThat(content(after2)).isEqualTo(content(before2));
            assertThat(content(after1)).extracting(m -> m.get("entryId")).doesNotHaveDuplicates()
                    .contains(lateEntry.toString());
            assertThat(jdbc2.queryForObject("select count(*) from movement where owner_id in (?, ?)",
                    Integer.class, u1, u2)).isEqualTo(5);
            assertThat(jdbc2.queryForObject("select count(*) from transfer_outcome where transfer_id = ?",
                    Integer.class, transferId)).isEqualTo(1);
            assertThat(jdbc2.queryForObject("select count(*) from account_view where account_number in (?, ?)",
                    Integer.class, a1, a2)).isEqualTo(2);
            assertThat(totalsBefore.getFirst().get("debits")).isEqualTo("150.00");
            assertThat(jdbc2.queryForObject("select count(*) from outbox_message", Integer.class)).isZero();
        }
        assertThat(late).isNotBlank();
    }

    private Map<String, Object> get(String port, UUID user, String query) throws Exception {
        HttpResponse<String> r = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/movements?" + query))
                        .header("X-User-Id", user.toString()).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(200);
        @SuppressWarnings("unchecked")
        Map<String, Object> body = JSON.readValue(r.body(), Map.class);
        return body;
    }
}
