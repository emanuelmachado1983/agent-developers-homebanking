package com.homebanking.messaging.it;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * H-9: a poison outbox row's WARN is throttled: logged at its first failure and when the H-1 threshold is reached
 * only, not on every relay run (every 500 ms in production). A new failure streak (another row) logs again.
 * Each {@code publishPending()} call is one relay run (the scheduled relay is disabled by the support class).
 */
@TestPropertySource(properties = "homebanking.messaging.outbox.relay.failure-threshold=4")
class RelayWarnThrottlingIntegrationTest extends RelayFailureThresholdTestSupport {

    private static final int THRESHOLD = 4;

    private static List<String> warnLines(CapturedOutput output, String messageId) {
        return output.getAll().lines().filter(l -> l.contains(" WARN ") && l.contains(messageId)).toList();
    }

    // H-9 (+ H-1): WARN at the first failure and at the threshold only
    @Test
    void poisonRow_warnIsLoggedOnlyAtFirstFailureAndAtThreshold(CapturedOutput output) {
        String key = UUID.randomUUID().toString();
        String first = write(key, "warn-first");
        String second = write(key, "warn-second");

        relay.publishPending();
        assertThat(warnLines(output, first)).as("WARN at the first failure").hasSize(1);
        assertThat(errorLines(output, first)).isEmpty();

        for (int run = 2; run < THRESHOLD; run++) {
            relay.publishPending();
            assertThat(warnLines(output, first)).as("no WARN at failure %d (threshold %d)", run, THRESHOLD)
                    .hasSize(1);
        }

        relay.publishPending();
        assertThat(warnLines(output, first)).as("WARN again when the threshold is reached").hasSize(2);
        assertThat(errorLines(output, first)).as("ERROR at the threshold (H-1)").hasSize(1);

        for (int run = 0; run < 3 * THRESHOLD; run++) {
            relay.publishPending();
        }
        assertThat(warnLines(output, first)).as("no more WARN after the threshold").hasSize(2);
        assertThat(errorLines(output, first)).as("no more ERROR after the threshold").hasSize(1);
        assertThat(warnLines(output, second)).as("later rows are not attempted (strict order)").isEmpty();

        // Kafka comes back: both rows go out (the streak ends with a success)
        kafkaComesBack();
        await().atMost(Duration.ofSeconds(60)).until(() -> {
            relay.publishPending();
            return rows(key).stream().allMatch(r -> r.getPublishedAt() != null);
        });

        // A new streak for another row: WARN at its first failure and at the threshold again
        kafkaGoesDown();
        String third = write(key, "warn-third");
        relay.publishPending();
        assertThat(warnLines(output, third)).as("new streak: WARN at its first failure").hasSize(1);
        for (int run = 2; run <= THRESHOLD + 3; run++) {
            relay.publishPending();
        }
        assertThat(warnLines(output, third)).as("new streak: first failure + threshold").hasSize(2);
        assertThat(errorLines(output, third)).hasSize(1);
        assertThat(warnLines(output, first)).as("the old row is not logged again").hasSize(2);
    }
}
