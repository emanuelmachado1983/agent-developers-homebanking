package com.homebanking.messaging.it.app;

import com.homebanking.contracts.v1.UserRegistered;
import com.homebanking.messaging.outbox.OutboxWriter;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/** An HTTP flow that writes one message to the outbox (as a service's use case would). */
@RestController
class TestOutboxController {

    private final OutboxWriter outboxWriter;
    private final TransactionTemplate transactionTemplate;

    TestOutboxController(OutboxWriter outboxWriter, TransactionTemplate transactionTemplate) {
        this.outboxWriter = outboxWriter;
        this.transactionTemplate = transactionTemplate;
    }

    @PostMapping("/test/outbox/{key}")
    void write(@PathVariable String key) {
        transactionTemplate.executeWithoutResult(status -> outboxWriter.write(MessagingTestApplication.HTTP_OUT, key,
                new UserRegistered(UUID.randomUUID(), "http@example.com", "Http Flow", Instant.now())));
    }
}
