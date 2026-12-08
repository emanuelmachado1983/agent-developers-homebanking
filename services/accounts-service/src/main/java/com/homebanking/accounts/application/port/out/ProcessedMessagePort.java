package com.homebanking.accounts.application.port.out;

/** First idempotency level: consumed messages by {@code messageId}, in the consumer's transaction. */
public interface ProcessedMessagePort {

    /** @return {@code true} the first time (and records it), {@code false} if the message was already processed */
    boolean markProcessed(String messageId);
}
