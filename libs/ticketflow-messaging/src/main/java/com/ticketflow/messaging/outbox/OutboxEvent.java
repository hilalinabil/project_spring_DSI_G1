package com.ticketflow.messaging.outbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A message waiting to be published (transactional outbox). Written in the SAME
 * database transaction as the business change, so the two are committed or
 * rolled back together; {@link OutboxRelay} publishes it to Kafka afterwards.
 * The id is a database sequence: the relay publishes in commit-ish order.
 */
@Entity
@Table(name = "outbox_events", indexes = @Index(name = "idx_outbox_unpublished", columnList = "publishedAt, id"))
public class OutboxEvent {

    /** 1 MiB: far above any TicketFlow message; makes MySQL use MEDIUMTEXT. */
    public static final int MAX_PAYLOAD_LENGTH = 1_048_576;

    static final int MAX_ERROR_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false, unique = true)
    private UUID messageId;

    @Column(nullable = false, updatable = false, length = 64)
    private String type;

    @Column(nullable = false, updatable = false, length = 128)
    private String topic;

    @Column(nullable = false, updatable = false, length = 128)
    private String messageKey;

    /**
     * The JSON envelope. The length matters: without it, @Lob String is 255
     * long and MySQL creates a TINYTEXT (255 bytes) that rejects real messages.
     * With it, MySQL creates a MEDIUMTEXT (16 MB), H2 a CLOB.
     */
    @Lob
    @Column(nullable = false, updatable = false, length = MAX_PAYLOAD_LENGTH)
    private String payload;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant publishedAt;

    @Column(nullable = false)
    private int attempts;

    @Column(length = MAX_ERROR_LENGTH)
    private String lastError;

    protected OutboxEvent() {
        // required by JPA
    }

    public OutboxEvent(UUID messageId, String type, String topic, String messageKey, String payload) {
        this.messageId = messageId;
        this.type = type;
        this.topic = topic;
        this.messageKey = messageKey;
        this.payload = payload;
        this.createdAt = Instant.now();
    }

    void markPublished() {
        this.publishedAt = Instant.now();
        this.attempts++;
        this.lastError = null;
    }

    void markFailed(String error) {
        this.attempts++;
        this.lastError = error == null ? null
                : error.substring(0, Math.min(error.length(), MAX_ERROR_LENGTH));
    }

    public Long getId() { return id; }
    public UUID getMessageId() { return messageId; }
    public String getType() { return type; }
    public String getTopic() { return topic; }
    public String getMessageKey() { return messageKey; }
    public String getPayload() { return payload; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getPublishedAt() { return publishedAt; }
    public int getAttempts() { return attempts; }
    public String getLastError() { return lastError; }
}
