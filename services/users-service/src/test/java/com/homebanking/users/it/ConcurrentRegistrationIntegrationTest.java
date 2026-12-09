package com.homebanking.users.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Simultaneous registrations of the same email (any case) or the same DNI: exactly one wins, the others get 409,
 * never a 500, never two users, never two events. Not @Transactional: real concurrent HTTP requests.
 */
@ExtendWith(OutputCaptureExtension.class)
class ConcurrentRegistrationIntegrationTest extends UsersIntegrationTestSupport {


    // AC-001-03 (two simultaneous registrations of the same email); email/DNI/SQL never logged on the 409 path
    @RepeatedTest(3)
    void twoSimultaneousRegistrations_sameEmail_exactlyOne201AndOne409(CapturedOutput output) throws Exception {
        String email = uniqueEmail();
        List<String> dnis = new ArrayList<>();
        List<String> names = new ArrayList<>();
        List<HttpResponse<String>> responses = race(2, i -> {
            String dni = uniqueDni();
            String name = uniqueFullName();
            dnis.add(dni);
            names.add(name);
            return body(email, name, dni, VALID_PASSWORD);
        });

        assertOneWinner(responses, "EMAIL_ALREADY_EXISTS");
        assertThat(jdbc.queryForObject("select count(*) from users where email = ?", Integer.class, email))
                .isEqualTo(1);
        // D-001-04: email, DNI and full name never logged
        List<String> personal = new ArrayList<>(dnis);
        personal.addAll(names);
        personal.add(email);
        assertNoPersonalDataOrSqlLogged(output, personal);
    }

    // AC-001-03 / AC-001-05: same email in different letter cases, many threads; the email (any case) never logged
    @RepeatedTest(2)
    void manySimultaneousRegistrations_sameEmailDifferentCase_oneUserAndOneEvent(CapturedOutput output)
            throws Exception {
        String local = "race-" + UUID.randomUUID();
        List<String> variants = List.of(local + "@example.com", local.toUpperCase(Locale.ROOT) + "@EXAMPLE.COM",
                local + "@Example.com", "Race-" + local.substring(5) + "@example.COM");
        List<String> names = new ArrayList<>();
        try (KafkaTestConsumer consumer = KafkaTestConsumer.forTopics(broker, USERS_EVENTS)) {
            List<HttpResponse<String>> responses = race(8, i -> {
                String name = uniqueFullName();
                names.add(name);
                return body(variants.get(i % variants.size()), name, uniqueDni(), VALID_PASSWORD);
            });

            assertOneWinner(responses, "EMAIL_ALREADY_EXISTS");
            String lower = (local + "@example.com");
            assertThat(jdbc.queryForObject("select count(*) from users where lower(email) = ?", Integer.class, lower))
                    .isEqualTo(1);

            List<ConsumerRecord<String, String>> all = drainUsingSentinel(consumer);
            assertThat(all).filteredOn(r -> r.value().toLowerCase(Locale.ROOT).contains(lower)).hasSize(1);
        }
        // case-insensitive check on the local part covers every variant of the email; D-001-04: full names too
        List<String> personal = new ArrayList<>(names);
        personal.add(local);
        assertNoPersonalDataOrSqlLogged(output, personal);
    }

    // AC-001-03: same DNI at the same time; the DNI never reaches the logs (users-service CLAUDE.md)
    @RepeatedTest(2)
    void manySimultaneousRegistrations_sameDni_oneUserAndDniNeverLogged(CapturedOutput output) throws Exception {
        String dni = uniqueDni();
        List<String> emails = new ArrayList<>();
        List<String> names = new ArrayList<>();
        List<HttpResponse<String>> responses = race(8, i -> {
            String email = uniqueEmail();
            String name = uniqueFullName();
            emails.add(email);
            names.add(name);
            return body(email, name, dni, VALID_PASSWORD);
        });

        assertOneWinner(responses, "DNI_ALREADY_EXISTS");
        assertThat(jdbc.queryForObject("select count(*) from users where dni = ?", Integer.class, dni)).isEqualTo(1);
        assertThat(output.getAll()).doesNotContain(dni, VALID_PASSWORD);
        List<String> personal = new ArrayList<>(emails);
        personal.addAll(names);
        personal.add(dni);
        assertNoPersonalDataOrSqlLogged(output, personal);
        responses.forEach(r -> assertThat(r.body()).doesNotContain(dni));
    }

    /**
     * Case-insensitive: none of the values appears in the captured output, and no line carries a SQL statement or a
     * constraint-violation message (those carry the bound values).
     */
    private static void assertNoPersonalDataOrSqlLogged(CapturedOutput output, List<String> values) {
        String lowerAll = output.getAll().toLowerCase(Locale.ROOT);
        for (String value : values) {
            assertThat(lowerAll).as("logs must not contain personal data %s", value)
                    .doesNotContain(value.toLowerCase(Locale.ROOT));
        }
        assertThat(lowerAll).as("logs must not contain SQL or constraint-violation details")
                .doesNotContain("insert into users", "insert into \"users\"", "sql statement",
                        "unique index or primary key violation", "binding parameter", "sqlstate", "sql error",
                        "constraintviolationexception", "dataintegrityviolationexception");
    }

    private List<HttpResponse<String>> race(int threads, IntFunction<String> bodyFor) throws Exception {
        List<String> bodies = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            bodies.add(bodyFor.apply(i));
        }
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        try (HttpClient client = HttpClient.newHttpClient()) {
            List<Future<HttpResponse<String>>> futures = new ArrayList<>();
            for (String b : bodies) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return httpPost(client, "/api/auth/register", b);
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<HttpResponse<String>> responses = new ArrayList<>();
            for (Future<HttpResponse<String>> f : futures) {
                responses.add(f.get(60, TimeUnit.SECONDS));
            }
            return responses;
        } finally {
            executor.shutdownNow();
        }
    }

    private static void assertOneWinner(List<HttpResponse<String>> responses, String loserCode) {
        List<String> summary = responses.stream().map(r -> r.statusCode() + " " + r.body()).toList();
        assertThat(responses).as(summary.toString()).filteredOn(r -> r.statusCode() == 201).hasSize(1);
        assertThat(responses).as(summary.toString()).filteredOn(r -> r.statusCode() != 201)
                .allSatisfy(r -> {
                    assertThat(r.statusCode()).isEqualTo(409);
                    Map<String, Object> problem = json(r.body());
                    assertThat(problem).containsEntry("errorCode", loserCode);
                    assertNoInternals(r.body());
                });
    }
}
