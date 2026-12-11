package com.ticketflow.bookingservice.entity;

import com.ticketflow.bookingservice.exception.InvalidBookingStateException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * A booking only stores the ids of the customer and the event: they live in
 * other services (and other databases). The price is a snapshot taken from
 * event-service when the booking is made. Status transitions: see
 * {@link BookingStatus}. {@code @Version}: the expiry job, a payment and a
 * cancellation can race on the same booking; the loser fails and is retried
 * (Kafka) or reported (409), never silently overwritten.
 */
@Entity
@Table(name = "bookings", indexes = {
        @Index(name = "idx_bookings_customer_id", columnList = "customerId"),
        @Index(name = "idx_bookings_status_expires", columnList = "status, expiresAt")})
public class Booking {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long customerId;

    @Column(nullable = false, updatable = false)
    private Long eventId;

    @Column(nullable = false, updatable = false)
    private int quantity;

    @Column(nullable = false, updatable = false, precision = 10, scale = 2)
    private BigDecimal unitPrice;

    @Column(nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal totalPrice;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BookingStatus status;

    @Enumerated(EnumType.STRING)
    @Column(length = 32)
    private CancellationReason cancellationReason;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    /** Payment deadline (PENDING_PAYMENT only). */
    private Instant expiresAt;

    private Instant updatedAt;

    @Version
    private Long version;

    protected Booking() {
        // required by JPA
    }

    /** A new booking, before its seats are reserved; totalPrice = unitPrice x quantity. */
    public Booking(Long customerId, Long eventId, int quantity, BigDecimal unitPrice) {
        this.customerId = customerId;
        this.eventId = eventId;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
        this.totalPrice = unitPrice.multiply(BigDecimal.valueOf(quantity));
        this.status = BookingStatus.RESERVING;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    /** RESERVING -> PENDING_PAYMENT: seats are held until {@code deadline}. */
    public void awaitPayment(Instant deadline) {
        require(BookingStatus.RESERVING, "put on hold for payment");
        this.status = BookingStatus.PENDING_PAYMENT;
        this.expiresAt = deadline;
        this.updatedAt = Instant.now();
    }

    /** PENDING_PAYMENT -> CONFIRMED. */
    public void confirm() {
        require(BookingStatus.PENDING_PAYMENT, "confirmed");
        this.status = BookingStatus.CONFIRMED;
        this.expiresAt = null;
        this.updatedAt = Instant.now();
    }

    /** Any status but CANCELLED -> CANCELLED. A customer cannot cancel a booking that is still RESERVING. */
    public void cancel(CancellationReason reason) {
        if (status == BookingStatus.CANCELLED
                || (reason == CancellationReason.CUSTOMER && status == BookingStatus.RESERVING)) {
            throw new InvalidBookingStateException(id, status, "cancelled");
        }
        this.status = BookingStatus.CANCELLED;
        this.cancellationReason = reason;
        this.expiresAt = null;
        this.updatedAt = Instant.now();
    }

    private void require(BookingStatus expected, String action) {
        if (status != expected) {
            throw new InvalidBookingStateException(id, status, action);
        }
    }

    public Long getId() { return id; }
    public Long getCustomerId() { return customerId; }
    public Long getEventId() { return eventId; }
    public int getQuantity() { return quantity; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public BigDecimal getTotalPrice() { return totalPrice; }
    public BookingStatus getStatus() { return status; }
    public CancellationReason getCancellationReason() { return cancellationReason; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Long getVersion() { return version; }
}
