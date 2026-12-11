package com.ticketflow.messaging.inbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * "This consumer already handled this message." The id is consumer + message id:
 * two consumers in the same service (e.g. booking-service's payment listeners)
 * each process a message once.
 */
@Entity
@Table(name = "processed_messages")
public class ProcessedMessage {

    @Id
    @Column(length = 120)
    private String id;

    @Column(nullable = false, updatable = false)
    private UUID messageId;

    @Column(nullable = false, updatable = false, length = 80)
    private String consumer;

    @Column(nullable = false, updatable = false)
    private Instant processedAt;

    protected ProcessedMessage() {
        // required by JPA
    }

    ProcessedMessage(String consumer, UUID messageId) {
        this.id = key(consumer, messageId);
        this.consumer = consumer;
        this.messageId = messageId;
        this.processedAt = Instant.now();
    }

    static String key(String consumer, UUID messageId) {
        return consumer + ":" + messageId;
    }

    public String getId() { return id; }
    public UUID getMessageId() { return messageId; }
    public String getConsumer() { return consumer; }
    public Instant getProcessedAt() { return processedAt; }
}
