package com.homebanking.users.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.users.application.port.out.UserEventPublisher;
import com.homebanking.users.domain.User;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/**
 * users-service CLAUDE.md / ARCHITECTURE outbox: UserRegistered.v1 is written in the same transaction as the insert,
 * so a registration that rolls back AFTER the message was written publishes nothing and stores nothing.
 */
class RegistrationRollbackIntegrationTest extends UsersIntegrationTestSupport {

    @MockitoSpyBean
    UserEventPublisher eventPublisher;

    // AC-001-06 (rolled-back registration)
    @Test
    void registration_rolledBackAfterWritingTheEvent_publishesNothingAndStoresNoUser() throws Exception {
        String email = uniqueEmail();
        String dni = uniqueDni();
        AtomicReference<String> failFor = new AtomicReference<>(email);
        doAnswer(invocation -> {
            invocation.callRealMethod();                          // the outbox row is written...
            User user = invocation.getArgument(0);
            if (user.email().equals(failFor.get())) {
                throw new IllegalStateException("simulated failure after outbox write");   // ...then rolled back
            }
            return null;
        }).when(eventPublisher).userRegistered(any());

        try (KafkaTestConsumer consumer = KafkaTestConsumer.forTopics(broker, USERS_EVENTS);
             HttpClient client = HttpClient.newHttpClient()) {
            Integer outboxBefore = jdbc.queryForObject("select count(*) from outbox_message", Integer.class);

            HttpResponse<String> failed = httpPost(client, "/api/auth/register",
                    body(email, "Rolled Back", dni, VALID_PASSWORD));

            assertThat(failed.statusCode()).isEqualTo(500);
            assertNoInternals(failed.body());
            assertThat(failed.body()).doesNotContain("simulated failure", dni, VALID_PASSWORD);
            assertThat(jdbc.queryForObject("select count(*) from outbox_message", Integer.class))
                    .isEqualTo(outboxBefore);
            assertThat(jdbc.queryForObject("select count(*) from users where email = ?", Integer.class, email))
                    .isZero();

            List<ConsumerRecord<String, String>> all = drainUsingSentinel(consumer);
            assertThat(all).noneMatch(r -> r.value().contains(email) || r.value().contains("Rolled Back"));

            // nothing was left behind: the same email and DNI can register now
            failFor.set(null);
            assertThat(httpPost(client, "/api/auth/register", body(email, "Second Try", dni, VALID_PASSWORD))
                    .statusCode()).isEqualTo(201);
        }
    }
}
