package com.homebanking.transfers.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Human-approved decisions D-004-06..10 of SPEC-004. */
class TransferDecisionsIntegrationTest extends TransfersIntegrationTestSupport {

    private String reversalFailureReason(UUID id) {
        return jdbc.queryForObject("select reversal_failure_reason from transfer where id = ?", String.class, id);
    }

    // D-004-08
    @Test
    void reversalRejected_persistsReversalReasonSeparately_keepsCreditReason_andHidesItFromRest() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        toCompensating(commands, saga);

        reply(saga, "AccountCreditRejected", op(saga.id(), "reversal"), saga.source(), "ACCOUNT_FROZEN");
        awaitStatus(saga.id(), "REQUIRES_ATTENTION");

        assertThat(reversalFailureReason(saga.id())).isEqualTo("ACCOUNT_FROZEN");
        assertThat(failureReason(saga.id())).isEqualTo("ACCOUNT_NOT_FOUND");
        String raw = getJson("/api/transfers/" + saga.id(), saga.sender()).getResponse().getContentAsString();
        assertThat(raw).doesNotContain("reversalFailureReason").doesNotContain("ACCOUNT_FROZEN");
        assertThat(json(raw)).doesNotContainKey("reversalFailureReason");
        String list = getJson("/api/transfers", saga.sender()).getResponse().getContentAsString();
        assertThat(list).doesNotContain("reversalFailureReason").doesNotContain("ACCOUNT_FROZEN");
    }

    // D-004-08
    @Test
    void reversalRejected_withReasonLongerThan255_isTruncated_andSagaStillRequiresAttentionWithoutDlt()
            throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Saga saga = newSaga(commands);
        toCompensating(commands, saga);

        String longReason = "R".repeat(400);
        reply(saga, "AccountCreditRejected", op(saga.id(), "reversal"), saga.source(), longReason);
        awaitStatus(saga.id(), "REQUIRES_ATTENTION");

        assertThat(reversalFailureReason(saga.id())).isEqualTo("R".repeat(255));
        assertThat(failureReason(saga.id())).isEqualTo("ACCOUNT_NOT_FOUND");
        dlt.drainToEnd();
        assertThat(dlt.records()).noneMatch(r -> saga.id().toString().equals(r.key()));
    }

    // D-004-10
    @Test
    void failedTransfer_senderSeesFailureReason_receiverSeesNullButStatus_inGetAndList() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        reply(saga, "AccountDebitRejected", op(saga.id(), "debit"), saga.source(), "INSUFFICIENT_FUNDS");
        awaitStatus(saga.id(), "FAILED");

        Map<String, Object> bySender = body(getJson("/api/transfers/" + saga.id(), saga.sender()));
        Map<String, Object> byReceiver = body(getJson("/api/transfers/" + saga.id(), saga.receiver()));
        assertThat(bySender.get("status")).isEqualTo("FAILED");
        assertThat(bySender.get("failureReason")).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(byReceiver.get("status")).isEqualTo("FAILED");
        assertThat(byReceiver).containsKey("failureReason");
        assertThat(byReceiver.get("failureReason")).isNull();

        assertThat(listItem(saga.sender(), saga.id()).get("failureReason")).isEqualTo("INSUFFICIENT_FUNDS");
        Map<String, Object> received = listItem(saga.receiver(), saga.id());
        assertThat(received.get("status")).isEqualTo("FAILED");
        assertThat(received.get("failureReason")).isNull();
    }

    // D-004-10 (compensated failure: reason is the credit rejection's, still hidden from the receiver)
    @Test
    void compensatedFailedTransfer_receiverDoesNotSeeFailureReason() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);
        toCompensating(commands, saga);
        reply(saga, "AccountCredited", op(saga.id(), "reversal"), saga.source(), null);
        awaitStatus(saga.id(), "FAILED");

        assertThat(body(getJson("/api/transfers/" + saga.id(), saga.sender())).get("failureReason"))
                .isEqualTo("ACCOUNT_NOT_FOUND");
        assertThat(body(getJson("/api/transfers/" + saga.id(), saga.receiver())).get("failureReason")).isNull();
        assertThat(listItem(saga.receiver(), saga.id()).get("failureReason")).isNull();
    }

    // D-004-07
    @Test
    void requiresAttention_publishesNothingOnTransfersEvents() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer events = consumer(TRANSFER_EVENTS);
        Saga saga = newSaga(commands);
        toCompensating(commands, saga);

        reply(saga, "AccountCreditRejected", op(saga.id(), "reversal"), saga.source(), "ACCOUNT_NOT_FOUND");
        awaitStatus(saga.id(), "REQUIRES_ATTENTION");

        awaitOutboxDrained();
        events.drainToEnd();
        assertThat(recordsOf(events, saga)).isEmpty();
    }

    // D-004-06
    @Test
    void listTransfers_hasExactlyThePageShape() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);

        Map<String, Object> page = body(getJson("/api/transfers?page=0&size=5", saga.sender()));

        assertThat(page).containsOnlyKeys("content", "page", "size", "totalElements", "totalPages");
        assertThat(((Number) page.get("page")).intValue()).isZero();
        assertThat(((Number) page.get("size")).intValue()).isEqualTo(5);
        assertThat(((Number) page.get("totalElements")).longValue()).isEqualTo(1);
        assertThat(((Number) page.get("totalPages")).intValue()).isEqualTo(1);
    }

    // D-004-09
    @Test
    void unknownRejectionReason_isStoredAsReceived() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        Saga saga = newSaga(commands);

        reply(saga, "AccountDebitRejected", op(saga.id(), "debit"), saga.source(), "Some_Weird reason");
        awaitStatus(saga.id(), "FAILED");

        assertThat(failureReason(saga.id())).isEqualTo("Some_Weird reason");
        assertThat(body(getJson("/api/transfers/" + saga.id(), saga.sender())).get("failureReason"))
                .isEqualTo("Some_Weird reason");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> listItem(UUID user, UUID id) throws Exception {
        List<Map<String, Object>> content = (List<Map<String, Object>>) body(getJson("/api/transfers", user))
                .get("content");
        return content.stream().filter(m -> id.toString().equals(m.get("id"))).findFirst().orElseThrow();
    }
}
