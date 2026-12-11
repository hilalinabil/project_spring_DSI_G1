package com.ticketflow.notificationservice.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A notification addressed to a customer: what the "inbox" page of the
 * front end shows, and what the channels (log, Telegram) deliver. The source
 * message id is unique: one Kafka message gives at most one notification.
 */
@Entity
@Table(name = "notifications", indexes = @Index(name = "idx_notifications_customer", columnList = "customerId, createdAt"))
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long customerId;

    @Column(updatable = false)
    private Long bookingId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 32)
    private NotificationType type;

    @Column(nullable = false, updatable = false, length = 500)
    private String message;

    @Column(nullable = false, updatable = false, unique = true)
    private UUID sourceMessageId;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected Notification() {
        // required by JPA
    }

    public Notification(Long customerId, Long bookingId, NotificationType type, String message, UUID sourceMessageId) {
        this.customerId = customerId;
        this.bookingId = bookingId;
        this.type = type;
        this.message = message;
        this.sourceMessageId = sourceMessageId;
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getCustomerId() { return customerId; }
    public Long getBookingId() { return bookingId; }
    public NotificationType getType() { return type; }
    public String getMessage() { return message; }
    public UUID getSourceMessageId() { return sourceMessageId; }
    public Instant getCreatedAt() { return createdAt; }
}
