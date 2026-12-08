package com.homebanking.messaging.it;

import com.homebanking.messaging.it.app.MessagingTestApplication;
import com.homebanking.messaging.outbox.OutboxMessage;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;

/**
 * One Spring context (cached) for the messaging integration tests: a servlet app with only the messaging library,
 * an embedded broker and the outbox relay running as in production.
 */
@SpringBootTest(classes = MessagingTestApplication.class,
        properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@EmbeddedKafka(partitions = 1,
        topics = {
                MessagingTestApplication.OUTBOX_COMMIT, MessagingTestApplication.OUTBOX_ROLLBACK,
                MessagingTestApplication.OUTBOX_ORDER, MessagingTestApplication.OUTBOX_COMMAND,
                MessagingTestApplication.OUTBOX_MISC, MessagingTestApplication.HTTP_OUT,
                MessagingTestApplication.MDC_OUT, MessagingTestApplication.INTERCEPTOR,
                MessagingTestApplication.CORRELATION_IN, MessagingTestApplication.CORRELATION_OUT,
                MessagingTestApplication.IDEMPOTENT, MessagingTestApplication.ALWAYS_FAILS,
                MessagingTestApplication.POISON, MessagingTestApplication.INVALID,
                MessagingTestApplication.INVALID_PLAIN, MessagingTestApplication.GLOBAL_FAILS,
                MessagingTestApplication.GLOBAL_INVALID, MessagingTestApplication.GLOBAL_AMOUNTS,
                MessagingTestApplication.CUSTOM_RETRY},
        brokerProperties = {"group.initial.rebalance.delay.ms=0", "offsets.topic.num.partitions=1"})
abstract class MessagingIntegrationTestSupport {

    /** Generous: consumer-group coordination on a fresh embedded broker can be slow on some machines. */
    static final Duration KAFKA_TIMEOUT = Duration.ofSeconds(120);

    @Autowired
    EmbeddedKafkaBroker broker;

    @Autowired
    TransactionTemplate transactionTemplate;

    @Autowired
    EntityManager entityManager;

    List<OutboxMessage> outboxRows(String topic, String key) {
        return transactionTemplate.execute(status -> entityManager
                .createQuery("select m from OutboxMessage m where m.topic = :topic and m.messageKey = :key order by m.id",
                        OutboxMessage.class)
                .setParameter("topic", topic)
                .setParameter("key", key)
                .getResultList());
    }
}
