package com.homebanking.transfers.it;

import com.homebanking.testing.kafka.KafkaTestConsumer;
import com.homebanking.transfers.application.port.out.TransferMessagePublisher;
import com.homebanking.transfers.domain.TransferAction;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/**
 * State + outgoing message are one transaction: when the transaction rolls back AFTER the outbox row was written,
 * neither the state change nor the message survive.
 */
class TransferAtomicityIntegrationTest extends TransfersIntegrationTestSupport {

    @MockitoSpyBean
    TransferMessagePublisher publisher;

    // AC-004-01 (rollback): nothing stored, nothing published
    @Test
    void startTransfer_rolledBackAfterWritingTheDebit_storesNoTransferAndPublishesNothing() throws Exception {
        UUID sender = UUID.randomUUID();
        String source = openAccount(sender, "ARS");
        String destination = openAccount(UUID.randomUUID(), "ARS");
        KafkaTestConsumer commands = consumer(COMMANDS);
        int transfers = count("transfer");
        awaitOutboxDrained();
        int outbox = count("outbox_message");
        doAnswer(invocation -> {
            invocation.callRealMethod();   // the outbox row is written...
            throw new IllegalStateException("simulated failure after outbox write");   // ...then rolled back
        }).when(publisher).publish(any(TransferAction.SendDebit.class));

        MvcResult result = postTransfer(sender, null, transferBody(source, destination, "\"7.77\"", "atomic"));

        assertThat(result.getResponse().getStatus()).isEqualTo(500);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("simulated failure", "IllegalState");
        assertThat(count("transfer")).isEqualTo(transfers);
        assertThat(count("outbox_message")).isEqualTo(outbox);
        commands.drainToEnd();
        assertThat(commands.records()).noneMatch(r -> r.value().contains("7.77") && r.value().contains(source));
    }

    // AC-004-03 (rollback): the reply's state change and its command are one unit
    @Test
    void accountDebited_whenTheTransactionRollsBack_keepsPendingAndSendsNoCredit() throws Exception {
        KafkaTestConsumer commands = consumer(COMMANDS);
        KafkaTestConsumer dlt = consumer(REPLIES_DLT);
        Saga saga = newSaga(commands);
        AtomicReference<UUID> failFor = new AtomicReference<>(saga.id());
        doAnswer(invocation -> {
            TransferAction.SendCredit credit = invocation.getArgument(0);
            invocation.callRealMethod();
            if (failFor.get().equals(credit.sagaId())) {
                throw new IllegalStateException("simulated failure after outbox write");
            }
            return null;
        }).when(publisher).publish(any(TransferAction.SendCredit.class));

        reply(saga, "AccountDebited", op(saga.id(), "debit"), saga.source(), null);

        // the failing record is retried and finally dead-lettered; every attempt rolled back
        dlt.awaitRecord(saga.id().toString(), TIMEOUT);
        assertThat(status(saga.id())).isEqualTo("PENDING");
        assertThat(settledRecords(commands, saga, "CreditAccount.v1")).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from outbox_message where payload like ?", Integer.class,
                "%" + op(saga.id(), "credit") + "%")).isZero();
    }
}
