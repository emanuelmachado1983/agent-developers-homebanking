package com.homebanking.transfers.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.transfers.application.port.in.TransferReply;
import com.homebanking.transfers.application.port.in.TransferTimeoutUseCase;
import com.homebanking.transfers.application.port.out.TransferPort;
import com.homebanking.transfers.domain.Transfer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SPEC-008 tests: a controllable Clock, small timeouts and no scheduled job (the test runs one scan itself with
 * {@link TransferTimeoutUseCase#resendDueCommands()}). Policy: timeout(1)=10s, timeout(2)=20s, timeout(3)=30s (cap),
 * timeout(4)=30s, 4 attempts (the first send + 3 re-sends).
 */
@Import(TestClockConfig.class)
@TestPropertySource(properties = {
        "transfers.saga.timeout.first=10s",
        "transfers.saga.timeout.multiplier=2",
        "transfers.saga.timeout.max=30s",
        "transfers.saga.max-attempts=4",
        "transfers.saga.timeout.batch-size=1000"})
abstract class SagaTimeoutIntegrationTestSupport extends TransfersIntegrationTestSupport {

    static final Duration FIRST = Duration.ofSeconds(10);
    static final Duration SECOND = Duration.ofSeconds(20);
    static final Duration CAP = Duration.ofSeconds(30);

    @Autowired
    MutableClock clock;
    @Autowired
    TransferTimeoutUseCase timeoutUseCase;
    @Autowired
    TransferPort transferPort;

    /** Moves the clock and runs one scan of the timeout job. */
    void advanceAndScan(Duration duration) {
        clock.advance(duration);
        timeoutUseCase.resendDueCommands();
    }

    void setAndScan(Instant instant) {
        clock.set(instant);
        timeoutUseCase.resendDueCommands();
    }

    Transfer transfer(UUID id) {
        return transferPort.findById(id).orElseThrow();
    }

    static TransferReply replyOf(UUID sagaId, UUID operationId, String reason) {
        return new TransferReply(UUID.randomUUID().toString(), operationId, sagaId, reason);
    }

    // ---- outbox rows (written in the same transaction as the state: deterministic, no waiting for Kafka)

    /** Rows of the outbox of that type whose payload mentions the operationId (a command of one saga step). */
    int outboxCommands(String messageType, UUID operationId) {
        return jdbc.queryForObject("select count(*) from outbox_message where message_type = ? and payload like ?",
                Integer.class, messageType, "%" + operationId + "%");
    }

    int debitCommands(UUID sagaId) {
        return outboxCommands("DebitAccount.v1", op(sagaId, "debit"));
    }

    int creditCommands(UUID sagaId) {
        return outboxCommands("CreditAccount.v1", op(sagaId, "credit"));
    }

    int reversalCommands(UUID sagaId) {
        return outboxCommands("CreditAccount.v1", op(sagaId, "reversal"));
    }

    /** TransferCompleted / TransferFailed rows of the saga. */
    int finalEvents(UUID sagaId) {
        return jdbc.queryForObject("select count(*) from outbox_message where message_type in "
                + "('TransferCompleted.v1','TransferFailed.v1') and payload like ?", Integer.class,
                "%" + sagaId + "%");
    }

    // ---- messages on the topics

    /** Settled CreditAccount.v1 messages of one step (operationId distinguishes the credit from the reversal). */
    List<ConsumerRecord<String, String>> creditsWithOp(KafkaTestConsumer commands, Saga saga, UUID operationId) {
        return settledRecords(commands, saga, "CreditAccount.v1").stream()
                .filter(r -> r.value().contains(operationId.toString())).toList();
    }

    static Map<String, Object> payload(ConsumerRecord<String, String> record) {
        return json(record.value());
    }

    static String messageId(ConsumerRecord<String, String> record) {
        return KafkaTestConsumer.headers(record).get("messageId");
    }
}
