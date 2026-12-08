package com.homebanking.messaging.idempotency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** A consumed message, recorded in the same transaction as its effect. */
@Entity
@Table(name = "processed_message")
public class ProcessedMessage {

    /** Longest {@code messageId} the table can store (H-4: a longer one is an invalid message). */
    public static final int MESSAGE_ID_MAX_LENGTH = 100;

    @Id
    @Column(name = "message_id", nullable = false, length = MESSAGE_ID_MAX_LENGTH)
    private String messageId;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt;

    protected ProcessedMessage() {
    }

    public ProcessedMessage(String messageId, Instant processedAt) {
        this.messageId = messageId;
        this.processedAt = processedAt;
    }

    public String getMessageId() {
        return messageId;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }
}
