package com.homebanking.accounts.adapter.out.messaging;

import com.homebanking.accounts.application.port.out.ProcessedMessagePort;
import com.homebanking.messaging.idempotency.IdempotencyGuard;
import org.springframework.stereotype.Component;

/** {@code processed_message} of libs/messaging, in the consumer's transaction. */
@Component
class IdempotencyGuardProcessedMessageAdapter implements ProcessedMessagePort {

    private final IdempotencyGuard idempotencyGuard;

    IdempotencyGuardProcessedMessageAdapter(IdempotencyGuard idempotencyGuard) {
        this.idempotencyGuard = idempotencyGuard;
    }

    @Override
    public boolean markProcessed(String messageId) {
        return idempotencyGuard.markProcessed(messageId);
    }
}
