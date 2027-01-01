package com.ticketflow.paymentservice.entity;

import com.ticketflow.paymentservice.exception.InvalidPaymentStateException;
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
 * One payment per booking (created from BookingCreated: the amount comes from
 * booking-service, never from the client). Card data is NEVER stored: only the
 * last 4 digits, for the receipt.
 */
@Entity
@Table(name = "payments", indexes = @Index(name = "idx_payments_customer_id", columnList = "customerId"))
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false, unique = true)
    private Long bookingId;

    @Column(nullable = false, updatable = false)
    private Long customerId;

    @Column(nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private PaymentStatus status;

    /** Payment deadline, copied from the booking (informative: booking-service enforces it). */
    private Instant expiresAt;

    @Column(length = 4)
    private String cardLast4;

    @Column(nullable = false)
    private int failedAttempts;

    @Column(length = 200)
    private String lastFailureReason;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant paidAt;

    private Instant updatedAt;

    @Version
    private Long version;

    protected Payment() {
        // required by JPA
    }

    public Payment(Long bookingId, Long customerId, BigDecimal amount, Instant expiresAt) {
        this.bookingId = bookingId;
        this.customerId = customerId;
        this.amount = amount;
        this.expiresAt = expiresAt;
        this.status = PaymentStatus.PENDING;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    public void succeed(String cardLast4) {
        requirePending("paid");
        this.status = PaymentStatus.SUCCEEDED;
        this.cardLast4 = cardLast4;
        this.paidAt = Instant.now();
        this.lastFailureReason = null;
        this.updatedAt = paidAt;
    }

    /** A declined card: the payment stays PENDING, the customer may try again. */
    public void fail(String cardLast4, String reason) {
        requirePending("paid");
        this.cardLast4 = cardLast4;
        this.failedAttempts++;
        this.lastFailureReason = reason;
        this.updatedAt = Instant.now();
    }

    /** The booking was cancelled: PENDING -> CANCELLED, SUCCEEDED -> REFUNDED, otherwise nothing. */
    public PaymentStatus onBookingCancelled() {
        if (status == PaymentStatus.PENDING) {
            status = PaymentStatus.CANCELLED;
        } else if (status == PaymentStatus.SUCCEEDED) {
            status = PaymentStatus.REFUNDED;
        }
        updatedAt = Instant.now();
        return status;
    }

    private void requirePending(String action) {
        if (status != PaymentStatus.PENDING) {
            throw new InvalidPaymentStateException(bookingId, status, action);
        }
    }

    /**
     * No payment after the booking's deadline: booking-service cancels unpaid
     * bookings shortly after it (with a grace period that covers a payment
     * accepted just before the deadline).
     */
    public void requireOpenAt(Instant now) {
        requirePending("paid");
        if (expiresAt != null && now.isAfter(expiresAt)) {
            throw InvalidPaymentStateException.windowClosed(bookingId);
        }
    }

    public Long getId() { return id; }
    public Long getBookingId() { return bookingId; }
    public Long getCustomerId() { return customerId; }
    public BigDecimal getAmount() { return amount; }
    public PaymentStatus getStatus() { return status; }
    public Instant getExpiresAt() { return expiresAt; }
    public String getCardLast4() { return cardLast4; }
    public int getFailedAttempts() { return failedAttempts; }
    public String getLastFailureReason() { return lastFailureReason; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getPaidAt() { return paidAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
