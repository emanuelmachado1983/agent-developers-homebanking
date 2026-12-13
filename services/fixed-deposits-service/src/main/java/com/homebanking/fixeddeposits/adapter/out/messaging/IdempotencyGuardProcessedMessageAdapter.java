package com.homebanking.fixeddeposits.adapter.out.messaging;

import com.homebanking.messaging.idempotency.IdempotencyGuard;
import com.homebanking.fixeddeposits.application.port.out.ProcessedMessagePort;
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
