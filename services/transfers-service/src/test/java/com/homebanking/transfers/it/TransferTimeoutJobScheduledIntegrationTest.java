package com.homebanking.transfers.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The scheduled job itself (scheduling enabled, scan every 200 ms), driven only by the injected Clock: nothing is
 * re-sent while the clock does not move; once the deadline passes the job re-sends by itself. (AC-008-01, AC-008-03)
 */
@TestPropertySource(properties = {
        "transfers.saga.timeout.scheduling-enabled=true",
        "transfers.saga.timeout.scan-interval=200ms"})
class TransferTimeoutJobScheduledIntegrationTest extends SagaTimeoutIntegrationTestSupport {

    // AC-008-01, AC-008-03: the job uses the Clock (frozen: no re-send), then re-sends by itself at the deadline
    @Test
    void scheduledJob_followsTheClock_resendsOnlyWhenTheDeadlinePasses() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);

        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(debitCommands(saga.id())).as("the clock did not move: nothing is due").isEqualTo(1));

        clock.advance(FIRST.minusMillis(1));
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(debitCommands(saga.id())).as("1 ms before the deadline").isEqualTo(1));

        clock.advance(Duration.ofMillis(1));
        await().atMost(TIMEOUT).untilAsserted(() ->
                assertThat(debitCommands(saga.id())).as("the job re-sends on its own").isEqualTo(2));
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(debitCommands(saga.id())).as("only once for that deadline").isEqualTo(2));
        assertThat(settledRecords(commands, saga, "DebitAccount.v1")).hasSize(2);
    }
}
