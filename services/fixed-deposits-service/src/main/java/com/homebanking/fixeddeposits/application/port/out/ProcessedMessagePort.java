package com.homebanking.fixeddeposits.application.port.out;

/** Consumed messages already processed, recorded in the consumer's transaction. */
public interface ProcessedMessagePort {

    /** @return {@code true} the first time the messageId is seen, {@code false} if already processed */
    boolean markProcessed(String messageId);
}
